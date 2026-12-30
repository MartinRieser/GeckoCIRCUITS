import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  generateNativeCHeader,
  type NativeCLanguage,
  type NativeCScalarType,
} from '../model/nativeCHeaderGen';
import {
  emptyControlBlockConfig,
  syncHeaderPathExtension,
  type ControlBlockConfig,
} from '../model/controlBlockConfig';
import {
  hasDiskFileAccess,
  resolveSiblingPath,
  saveFileDirectNative,
} from '../desktop';
import { useLocalFsAvailable } from '../hooks/useLocalFsAvailable';

/** Props for {@link NativeCHeaderModal}. */
interface NativeCHeaderModalProps {
  /** Schematic block name used for the generated `*_gecko.h` filename and guard. */
  blockName: string;
  /** Ordered input port names mapped to `GECKO_IN_*` macros and struct fields. */
  inputLabels: string[];
  /** Ordered output port names mapped to `GECKO_OUT_*` macros and struct fields. */
  outputLabels: string[];
  /** Fast ISR execution mode (`0`=every step, `1`=fixed Hz, `2`=external trigger). */
  execMode: number;
  /** Slow task scheduling mode (`0`=disabled, `>0`=enabled). */
  slowTaskMode: number;
  /** Optional rich multi-task config. */
  blockConfig?: ControlBlockConfig;
  /** Optional callback to persist updated `blockConfig` (language / scalar selection). */
  onChangeConfig?: (next: ControlBlockConfig) => void;
  /** Full disk path of the open `.ipes` circuit (enables direct Save next to circuit in desktop mode). */
  circuitFilePath?: string | null;
  /** Invoked when the modal is closed. */
  onClose: () => void;
}

function toBase64Utf8(text: string): string {
  const bytes = new TextEncoder().encode(text);
  let bin = '';
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

/** Modal displaying the generated `*_gecko.h` single-header bridge and C99 starter source. */
export const NativeCHeaderModal: React.FC<NativeCHeaderModalProps> = ({
  blockName,
  inputLabels,
  outputLabels,
  execMode,
  slowTaskMode,
  blockConfig,
  onChangeConfig,
  circuitFilePath,
  onClose,
}) => {
  const [tab, setTab] = useState<'header' | 'skeleton'>('header');
  const [language, setLanguage] = useState<NativeCLanguage>(blockConfig?.headerLanguage ?? 'c');
  const [scalarType, setScalarType] = useState<NativeCScalarType>(blockConfig?.headerScalarType ?? 'float');
  const [copied, setCopied] = useState<'header' | 'skeleton' | null>(null);
  const localFsReady = useLocalFsAvailable();
  const canSaveHeaderToDisk = localFsReady && hasDiskFileAccess(circuitFilePath) && Boolean(circuitFilePath);
  const [saveMsg, setSaveMsg] = useState<string | null>(null);
  const [saveIsError, setSaveIsError] = useState(false);
  const saveMsgTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    return () => {
      if (saveMsgTimerRef.current !== null) {
        clearTimeout(saveMsgTimerRef.current);
      }
    };
  }, []);

  useEffect(() => {
    if (blockConfig) {
      setLanguage(blockConfig.headerLanguage);
      setScalarType(blockConfig.headerScalarType);
    }
  }, [blockConfig?.headerLanguage, blockConfig?.headerScalarType]);

  const handleLanguageChange = (nextLang: NativeCLanguage) => {
    setLanguage(nextLang);
    if (onChangeConfig) {
      const base = blockConfig ?? emptyControlBlockConfig();
      onChangeConfig({
        ...base,
        headerLanguage: nextLang,
        headerScalarType: scalarType,
        headerPath: syncHeaderPathExtension(base.headerPath, nextLang),
      });
    }
  };

  const handleScalarChange = (nextScalar: NativeCScalarType) => {
    setScalarType(nextScalar);
    if (onChangeConfig) {
      onChangeConfig({
        ...(blockConfig ?? emptyControlBlockConfig()),
        headerLanguage: language,
        headerScalarType: nextScalar,
      });
    }
  };
  const result = useMemo(
    () =>
      generateNativeCHeader({
        blockName,
        inputLabels,
        outputLabels,
        execMode,
        slowTaskMode,
        blockConfig,
        language,
        scalarType,
      }),
    [blockName, inputLabels, outputLabels, execMode, slowTaskMode, blockConfig, language, scalarType],
  );

  const copyText = async (text: string, which: 'header' | 'skeleton') => {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(which);
      setTimeout(() => setCopied(null), 1500);
    } catch {
      // Clipboard API unavailable in headless test environments
    }
  };

  const downloadFile = (filename: string, text: string) => {
    const blob = new Blob([text], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleSaveToDisk = async () => {
    const rawRel = blockConfig?.headerPath?.trim() || '';
    const rel = rawRel ? syncHeaderPathExtension(rawRel, language) : result.headerFilename;
    if (canSaveHeaderToDisk && circuitFilePath) {
      const target = resolveSiblingPath(circuitFilePath, rel);
      try {
        const ok = await saveFileDirectNative(target, toBase64Utf8(result.headerCode));
        setSaveIsError(!ok);
        setSaveMsg(ok ? `Saved to ${target}` : 'Save failed: local file bridge unavailable');
      } catch (err) {
        setSaveIsError(true);
        setSaveMsg(`Save failed: ${err instanceof Error ? err.message : String(err)}`);
      }
      if (saveMsgTimerRef.current !== null) {
        clearTimeout(saveMsgTimerRef.current);
      }
      saveMsgTimerRef.current = setTimeout(() => {
        setSaveMsg(null);
        saveMsgTimerRef.current = null;
      }, 3000);
    } else {
      downloadFile(result.headerFilename, result.headerCode);
    }
  };

  const skeletonName = result.skeletonFilename;
  const headerExt = language === 'cpp' ? '.hpp' : '.h';
  const skeletonLabel = language === 'cpp' ? 'C++20 Bridge' : 'C99 Skeleton';
  const modalTitle = language === 'cpp' ? 'C++20 Bridge Generator' : 'C Header Generator';

  return (
    <div
      style={{
        position: 'fixed',
        inset: 0,
        background: 'rgba(0,0,0,0.6)',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        zIndex: 2000,
      }}
      data-testid="nativec-header-modal"
    >
      <div
        style={{
          background: '#1e293b',
          color: '#e2e8f0',
          borderRadius: 8,
          padding: 16,
          width: 720,
          maxWidth: '95vw',
          maxHeight: '90vh',
          display: 'flex',
          flexDirection: 'column',
          gap: 10,
          border: '1px solid #334155',
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <h3 style={{ margin: 0, fontSize: 15 }}>
            {modalTitle} — {result.headerFilename}
          </h3>
          <button type="button" className="btn-secondary" onClick={onClose}>
            Close
          </button>
        </div>

        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
          <div style={{ display: 'flex', gap: 6 }}>
            <button
              type="button"
              className={tab === 'header' ? 'btn-primary' : 'btn-secondary'}
              onClick={() => setTab('header')}
            >
              {result.headerFilename}
            </button>
            <button
              type="button"
              className={tab === 'skeleton' ? 'btn-primary' : 'btn-secondary'}
              onClick={() => setTab('skeleton')}
            >
              {skeletonName} (starter)
            </button>
          </div>

          <div style={{ display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap', fontSize: 11 }}>
            <div style={{ display: 'flex', gap: 4, alignItems: 'center' }} role="group" aria-label="Target language">
              <span style={{ color: '#94a3b8' }}>Lang:</span>
              <button
                type="button"
                className={language === 'c' ? 'btn-primary' : 'btn-secondary'}
                onClick={() => handleLanguageChange('c')}
              >
                C99
              </button>
              <button
                type="button"
                className={language === 'cpp' ? 'btn-primary' : 'btn-secondary'}
                onClick={() => handleLanguageChange('cpp')}
              >
                C++20
              </button>
            </div>
            <div style={{ display: 'flex', gap: 4, alignItems: 'center' }} role="group" aria-label="Scalar precision">
              <span style={{ color: '#94a3b8' }}>Real:</span>
              <button
                type="button"
                className={scalarType === 'float' ? 'btn-primary' : 'btn-secondary'}
                onClick={() => handleScalarChange('float')}
              >
                float
              </button>
              <button
                type="button"
                className={scalarType === 'double' ? 'btn-primary' : 'btn-secondary'}
                onClick={() => handleScalarChange('double')}
              >
                double
              </button>
            </div>
          </div>
        </div>

        <pre
          style={{
            background: '#0f172a',
            padding: 10,
            borderRadius: 4,
            fontSize: 11,
            overflow: 'auto',
            maxHeight: '55vh',
            margin: 0,
            border: '1px solid #334155',
          }}
        >
          {tab === 'header' ? result.headerCode : result.cSkeletonCode}
        </pre>

        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
          <button type="button" className="btn-primary" onClick={() => copyText(result.headerCode, 'header')}>
            {copied === 'header' ? `Copied ${headerExt}!` : `Copy ${headerExt}`}
          </button>
          <button type="button" className="btn-secondary" onClick={handleSaveToDisk}>
            {canSaveHeaderToDisk ? `Save ${headerExt} next to circuit` : `Download ${result.headerFilename}`}
          </button>
          <button type="button" className="btn-secondary" onClick={() => copyText(result.cSkeletonCode, 'skeleton')}>
            {copied === 'skeleton' ? `Copied ${skeletonLabel}!` : `Copy ${skeletonLabel}`}
          </button>
          <button type="button" className="btn-secondary" onClick={() => downloadFile(skeletonName, result.cSkeletonCode)}>
            Download {skeletonName}
          </button>
          {saveMsg && <span style={{ fontSize: 11, color: saveIsError ? '#f87171' : '#4ade80' }}>{saveMsg}</span>}
        </div>
      </div>
    </div>
  );
};
