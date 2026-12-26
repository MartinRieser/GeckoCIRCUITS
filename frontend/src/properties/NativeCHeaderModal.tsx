import React, { useMemo, useState } from 'react';
import { generateNativeCHeader } from '../model/nativeCHeaderGen';
import type { ControlBlockConfig } from '../model/controlBlockConfig';
import { isDesktop, saveFileDirectNative } from '../desktop';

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

function resolveSiblingPath(circuitPath: string, relativeOrFilename: string): string {
  const sep = circuitPath.includes('\\') ? '\\' : '/';
  const lastSep = Math.max(circuitPath.lastIndexOf('/'), circuitPath.lastIndexOf('\\'));
  const dir = lastSep >= 0 ? circuitPath.slice(0, lastSep) : '';
  return dir ? `${dir}${sep}${relativeOrFilename}` : relativeOrFilename;
}

/** Modal displaying the generated `*_gecko.h` single-header bridge and C99 starter source. */
export const NativeCHeaderModal: React.FC<NativeCHeaderModalProps> = ({
  blockName,
  inputLabels,
  outputLabels,
  execMode,
  slowTaskMode,
  blockConfig,
  circuitFilePath,
  onClose,
}) => {
  const [tab, setTab] = useState<'header' | 'skeleton'>('header');
  const [copied, setCopied] = useState<'header' | 'skeleton' | null>(null);
  const [saveMsg, setSaveMsg] = useState<string | null>(null);
  const result = useMemo(
    () =>
      generateNativeCHeader({
        blockName,
        inputLabels,
        outputLabels,
        execMode,
        slowTaskMode,
        blockConfig,
      }),
    [blockName, inputLabels, outputLabels, execMode, slowTaskMode, blockConfig],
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
    const rel = blockConfig?.headerPath?.trim() || result.headerFilename;
    if (isDesktop() && circuitFilePath) {
      const target = resolveSiblingPath(circuitFilePath, rel);
      const ok = await saveFileDirectNative(target, toBase64Utf8(result.headerCode));
      setSaveMsg(ok ? `Saved to ${target}` : 'Save failed');
      setTimeout(() => setSaveMsg(null), 3000);
    } else {
      downloadFile(result.headerFilename, result.headerCode);
    }
  };

  const skeletonName = result.headerFilename.replace(/_gecko\.h$/, '.c');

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
            C Header Generator — {result.headerFilename}
          </h3>
          <button type="button" className="btn-secondary" onClick={onClose}>
            Close
          </button>
        </div>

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
            {copied === 'header' ? 'Copied .h!' : 'Copy .h'}
          </button>
          <button type="button" className="btn-secondary" onClick={handleSaveToDisk}>
            {isDesktop() && circuitFilePath ? 'Save .h next to circuit' : `Download ${result.headerFilename}`}
          </button>
          <button type="button" className="btn-secondary" onClick={() => copyText(result.cSkeletonCode, 'skeleton')}>
            {copied === 'skeleton' ? 'Copied C99!' : 'Copy C99 Skeleton'}
          </button>
          <button type="button" className="btn-secondary" onClick={() => downloadFile(skeletonName, result.cSkeletonCode)}>
            Download {skeletonName}
          </button>
          {saveMsg && <span style={{ fontSize: 11, color: '#4ade80' }}>{saveMsg}</span>}
        </div>
      </div>
    </div>
  );
};
