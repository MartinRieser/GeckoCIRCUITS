/**
 * Full-Viewport Dedicated Native C/C++ Block IDE Tab (NativeCViewTab).
 *
 * Mirrors ScriptViewTab's layout with:
 * - Library path attach / apply controls
 * - Live single-header `<block>_gecko.h` bridge & starter `.c` preview
 * - Manual Save Header + optional Auto-sync on circuit save (desktop mode)
 * - Pin table (net labels, local aliases, output Immediate bypass, box width)
 * - Drag-reorderable multi-task scheduler (Every Step, Fixed Hz, Pin Edge, Signal Edge, PWM Event, Divider)
 */
import { useMemo, useRef, useState } from 'react';
import type { EditorComponent, EditorWire } from '../model/types';
import { extractAvailableSignals } from '../model/componentSchema';
import {
  generateNativeCHeader,
  type NativeCLanguage,
  type NativeCScalarType,
} from '../model/nativeCHeaderGen';
import {
  canUseNativeLibraryDialog,
  hasDiskFileAccess,
  openNativeLibraryNative,
  resolveSiblingPath,
  saveFileDirectNative,
  type OpenFilePayload,
} from '../desktop';
import { useLocalFsAvailable } from '../hooks/useLocalFsAvailable';
import {
  BLOCK_CONFIG_PARAM_KEY,
  parseControlBlockConfig,
  resolvePortNames,
  serializeControlBlockConfig,
  syncHeaderPathExtension,
  type ControlBlockConfig,
} from '../model/controlBlockConfig';
import { ControlBlockPinsEditor } from './ControlBlockPinsEditor';
import { ControlBlockTasksEditor } from './ControlBlockTasksEditor';
import { clampInputTerminalCount, clampOutputTerminalCount } from './scriptBlockShared';

export interface NativeCViewTabProps {
  component: EditorComponent | null;
  allComponents?: EditorComponent[];
  wires?: EditorWire[];
  circuitFilePath?: string | null;
  onSetParameter: (name: string, key: string, value: number | string) => void;
  onSetLabel?: (
    component: string,
    side: 'x' | 'y',
    indexOrLabel: number | string,
    maybeLabel?: string,
  ) => void;
  onAttachNativeLibrary?: (
    componentName: string,
    file: File | OpenFilePayload,
  ) => boolean | void | Promise<boolean | void>;
}

function toBase64Utf8(text: string): string {
  const bytes = new TextEncoder().encode(text);
  let bin = '';
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

export function NativeCViewTab({
  component,
  allComponents = [],
  wires = [],
  circuitFilePath,
  onSetParameter,
  onSetLabel,
  onAttachNativeLibrary,
}: NativeCViewTabProps) {
  const fileRef = useRef<HTMLInputElement | null>(null);
  const localFsReady = useLocalFsAvailable();
  const canSaveHeaderToDisk = localFsReady && hasDiskFileAccess(circuitFilePath) && Boolean(circuitFilePath);
  const [previewTab, setPreviewTab] = useState<'header' | 'skeleton'>('header');
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [statusIsError, setStatusIsError] = useState(false);
  const [libPath, setLibPath] = useState<string>(String(component?.parameters?.['libraryPath'] ?? ''));
  const [localConfig, setLocalConfig] = useState<ControlBlockConfig>(() =>
    parseControlBlockConfig(component),
  );
  const [syncedKey, setSyncedKey] = useState<string>('');

  const compKey = `${component?.name ?? ''}|${String(component?.parameters?.[BLOCK_CONFIG_PARAM_KEY] ?? '')}|${String(component?.parameters?.['libraryPath'] ?? '')}`;
  if (component && compKey !== syncedKey) {
    setSyncedKey(compKey);
    setLocalConfig(parseControlBlockConfig(component));
    setLibPath(String(component.parameters?.['libraryPath'] ?? ''));
  }

  const inCount = Number(component?.parameters?.['anzXIN'] ?? component?.inputLabels?.length ?? 3);
  const outCount = Number(component?.parameters?.['anzYOUT'] ?? component?.outputLabels?.length ?? 2);

  const availableSignals = useMemo(
    () => extractAvailableSignals(allComponents, wires),
    [allComponents, wires],
  );
  const inPortNames = useMemo(
    () => resolvePortNames(component?.inputLabels, localConfig.inputPins, inCount, 'in'),
    [component?.inputLabels, localConfig.inputPins, inCount],
  );
  const outPortNames = useMemo(
    () => resolvePortNames(component?.outputLabels, localConfig.outputPins, outCount, 'out'),
    [component?.outputLabels, localConfig.outputPins, outCount],
  );

  const language: NativeCLanguage = localConfig.headerLanguage;
  const scalarType: NativeCScalarType = localConfig.headerScalarType;

  const generated = useMemo(
    () =>
      generateNativeCHeader({
        blockName: component?.name ?? 'CNATC',
        inputLabels: inPortNames,
        outputLabels: outPortNames,
        execMode: Math.round(Number(component?.parameters?.execMode ?? 0)),
        slowTaskMode: Math.round(Number(component?.parameters?.slowTaskMode ?? 0)),
        blockConfig: localConfig,
        language,
        scalarType,
      }),
    [component?.name, component?.parameters?.execMode, component?.parameters?.slowTaskMode, inPortNames, outPortNames, localConfig, language, scalarType],
  );

  if (!component) {
    return (
      <div className="scope-empty-state" style={{ height: '100%' }}>
        <div className="empty-icon">⚙</div>
        <h3>No NativeC Component Selected</h3>
        <p>Select a C Library Block (NativeC) in the schematic editor.</p>
      </div>
    );
  }

  const persistConfig = (next: ControlBlockConfig) => {
    setLocalConfig(next);
    onSetParameter(component.name, BLOCK_CONFIG_PARAM_KEY, serializeControlBlockConfig(next));
  };

  const flash = (msg: string, isError = false) => {
    setStatusMsg(msg);
    setStatusIsError(isError);
    setTimeout(() => setStatusMsg(null), 2500);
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

  const handleSaveHeader = async () => {
    const rel = localConfig.headerPath.trim() || generated.headerFilename;
    if (canSaveHeaderToDisk && circuitFilePath) {
      const target = resolveSiblingPath(circuitFilePath, rel);
      try {
        const ok = await saveFileDirectNative(target, toBase64Utf8(generated.headerCode));
        flash(
          ok ? `Saved ${rel}` : 'Save failed: local file bridge unavailable',
          !ok,
        );
      } catch (err) {
        flash(
          `Save failed: ${err instanceof Error ? err.message : String(err)}`,
          true,
        );
      }
    } else {
      downloadFile(generated.headerFilename, generated.headerCode);
      flash(`Downloaded ${generated.headerFilename}`);
    }
  };

  const handleCopy = async (text: string, label: string) => {
    try {
      await navigator.clipboard.writeText(text);
      flash(`Copied ${label}`);
    } catch {
      flash('Clipboard unavailable');
    }
  };

  const skeletonName = generated.skeletonFilename;
  const headerExt = language === 'cpp' ? '.hpp' : '.h';
  const skeletonExt = language === 'cpp' ? '.cpp' : '.c';
  const trimmedHeaderPath = localConfig.headerPath.trim();
  const headerPathMismatch =
    trimmedHeaderPath.length > 0 &&
    ((language === 'cpp' && /\.h$/i.test(trimmedHeaderPath)) ||
      (language === 'c' && /\.(hpp|hh|hxx)$/i.test(trimmedHeaderPath)));

  return (
    <div className="script-view-tab-container">
      {/* Header */}
      <div className="scope-tab-header script-tab-header">
        <div className="scope-tab-title-group">
          <div className="scope-badge-icon" style={{ fontSize: 18 }}>⚙</div>
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <span className="scope-tab-title" style={{ fontSize: 15, fontWeight: 600 }}>
                {component.name}
              </span>
              <span className="workspace-tab-badge" style={{ fontSize: 11 }}>
                Native C/C++ Block (SIL)
              </span>
              {statusMsg && (
                <span style={{ fontSize: 11, color: statusIsError ? '#f87171' : '#4ade80' }}>
                  {statusMsg}
                </span>
              )}
            </div>
            <div className="scope-tab-subtitle">
              Single-header bridge <code>{generated.headerFilename}</code> ·{' '}
              {localConfig.tasks.length > 0
                ? `${localConfig.tasks.length} scheduled task(s)`
                : 'Legacy gecko_step / gecko_slow_step ABI'}
            </div>
          </div>
        </div>

        <div className="script-tab-header-actions">
          <input
            ref={fileRef}
            type="file"
            accept=".dll,.so,.dylib"
            style={{ display: 'none' }}
            onChange={async (e) => {
              const f = e.target.files?.[0];
              e.target.value = '';
              if (f && onAttachNativeLibrary) {
                const ok = await onAttachNativeLibrary(component.name, f);
                if (ok === false) {
                  flash(`Failed to attach ${f.name}`, true);
                } else {
                  flash(`Attached ${f.name}`);
                }
              }
            }}
          />
          <button
            type="button"
            className="script-ide-btn"
            onClick={async () => {
              if (!canUseNativeLibraryDialog()) {
                fileRef.current?.click();
                return;
              }
              if (onAttachNativeLibrary) {
                const picked = await openNativeLibraryNative(circuitFilePath);
                if (picked.status === 'cancelled') return;
                if (picked.status === 'error') {
                  flash(picked.message, true);
                  return;
                }
                if (picked.status === 'picked') {
                  const ok = await onAttachNativeLibrary(component.name, picked.payload);
                  if (ok === false) {
                    flash(`Failed to attach ${picked.payload.name}`, true);
                  } else {
                    flash(`Attached ${picked.payload.name}`);
                  }
                  return;
                }
                // Command unavailable (remote browser or older desktop binary): use the file input fallback below.
              }
              fileRef.current?.click();
            }}
          >
            Attach Library…
          </button>
          <button
            type="button"
            className="script-ide-btn primary"
            onClick={handleSaveHeader}
          >
            {canSaveHeaderToDisk ? 'Save Header' : 'Download Header'}
          </button>
        </div>
      </div>

      {/* Main Split Workspace */}
      <div className="script-tab-workspace">
        {/* Left: Generated Single-Header Bridge & Starter C */}
        <div className="script-tab-editor-pane">
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              padding: '6px 10px',
              borderBottom: '1px solid rgba(148,163,184,0.2)',
              gap: 8,
              flexWrap: 'wrap',
            }}
          >
            <div style={{ display: 'flex', gap: 4 }}>
              <button
                type="button"
                className={`script-ide-btn${previewTab === 'header' ? ' primary' : ''}`}
                style={{ fontSize: 11, padding: '3px 10px' }}
                onClick={() => setPreviewTab('header')}
              >
                {generated.headerFilename}
              </button>
              <button
                type="button"
                className={`script-ide-btn${previewTab === 'skeleton' ? ' primary' : ''}`}
                style={{ fontSize: 11, padding: '3px 10px' }}
                onClick={() => setPreviewTab('skeleton')}
              >
                {skeletonName} (starter)
              </button>
            </div>
            <div style={{ display: 'flex', gap: 6, alignItems: 'center', flexWrap: 'wrap' }}>
              <div style={{ display: 'flex', gap: 3, alignItems: 'center' }} role="group" aria-label="Target language">
                <button
                  type="button"
                  className={`script-ide-btn${language === 'c' ? ' primary' : ''}`}
                  style={{ fontSize: 11, padding: '2px 7px' }}
                  onClick={() =>
                    persistConfig({
                      ...localConfig,
                      headerLanguage: 'c',
                      headerPath: syncHeaderPathExtension(localConfig.headerPath, 'c'),
                    })
                  }
                >
                  C99
                </button>
                <button
                  type="button"
                  className={`script-ide-btn${language === 'cpp' ? ' primary' : ''}`}
                  style={{ fontSize: 11, padding: '2px 7px' }}
                  onClick={() =>
                    persistConfig({
                      ...localConfig,
                      headerLanguage: 'cpp',
                      headerPath: syncHeaderPathExtension(localConfig.headerPath, 'cpp'),
                    })
                  }
                >
                  C++20
                </button>
              </div>
              <div style={{ display: 'flex', gap: 3, alignItems: 'center' }} role="group" aria-label="Scalar precision">
                <button
                  type="button"
                  className={`script-ide-btn${scalarType === 'float' ? ' primary' : ''}`}
                  style={{ fontSize: 11, padding: '2px 7px' }}
                  onClick={() => persistConfig({ ...localConfig, headerScalarType: 'float' })}
                >
                  float
                </button>
                <button
                  type="button"
                  className={`script-ide-btn${scalarType === 'double' ? ' primary' : ''}`}
                  style={{ fontSize: 11, padding: '2px 7px' }}
                  onClick={() => persistConfig({ ...localConfig, headerScalarType: 'double' })}
                >
                  double
                </button>
              </div>
              <button
                type="button"
                className="script-ide-btn"
                style={{ fontSize: 11, padding: '3px 8px' }}
                onClick={() =>
                  handleCopy(
                    previewTab === 'header' ? generated.headerCode : generated.cSkeletonCode,
                    previewTab === 'header' ? headerExt : skeletonExt,
                  )
                }
              >
                Copy
              </button>
              <button
                type="button"
                className="script-ide-btn"
                style={{ fontSize: 11, padding: '3px 8px' }}
                onClick={() =>
                  downloadFile(
                    previewTab === 'header' ? generated.headerFilename : skeletonName,
                    previewTab === 'header' ? generated.headerCode : generated.cSkeletonCode,
                  )
                }
              >
                Download
              </button>
            </div>
          </div>

          <div className="script-tab-editor-scroll" style={{ padding: 12, overflow: 'auto' }}>
            <pre
              style={{
                margin: 0,
                fontFamily: 'monospace',
                fontSize: 12,
                lineHeight: 1.5,
                whiteSpace: 'pre',
              }}
            >
              {previewTab === 'header' ? generated.headerCode : generated.cSkeletonCode}
            </pre>
          </div>
        </div>

        {/* Right: Library, Header Sync, Pin Table, Tasks Table */}
        <div className="script-tab-side-panel">
          <div className="sim-config-section">
            <div className="script-side-panel-title">📦 Shared Library &amp; Header Sync</div>
            <div className="prop-field">
              <label className="prop-label" htmlFor="nativec-tab-libpath">
                Library Path (.dll / .so / .dylib)
              </label>
              <div style={{ display: 'flex', gap: 4 }}>
                <input
                  id="nativec-tab-libpath"
                  type="text"
                  className="prop-input"
                  value={libPath}
                  onChange={(e) => setLibPath(e.target.value)}
                  onBlur={() => onSetParameter(component.name, 'libraryPath', libPath)}
                />
                <button
                  type="button"
                  className="script-ide-btn"
                  style={{ fontSize: 11, padding: '2px 8px' }}
                  onClick={() => {
                    onSetParameter(component.name, 'libraryPath', libPath);
                    flash('Path applied');
                  }}
                >
                  Apply
                </button>
              </div>
            </div>
            <div className="prop-field">
              <label className="prop-label" htmlFor="nativec-header-path">
                Header Relative Path
              </label>
              <input
                id="nativec-header-path"
                type="text"
                className="prop-input"
                placeholder={generated.headerFilename}
                value={localConfig.headerPath}
                onChange={(e) => persistConfig({ ...localConfig, headerPath: e.target.value })}
              />
              {headerPathMismatch && (
                <span style={{ fontSize: 11, color: '#fbbf24' }}>
                  Extension does not match {language === 'cpp' ? 'C++20 (.hpp)' : 'C99 (.h)'}
                </span>
              )}
            </div>
            <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 11, cursor: 'pointer' }}>
              <input
                type="checkbox"
                checked={localConfig.headerAutoSync}
                onChange={(e) =>
                  persistConfig({ ...localConfig, headerAutoSync: e.target.checked })
                }
              />
              Auto-sync header on circuit save (desktop mode)
            </label>
          </div>

          <div className="sim-config-section">
            <div className="script-side-panel-title">🔌 Pins &amp; Ports</div>
            <ControlBlockPinsEditor
              component={component}
              inCount={inCount}
              outCount={outCount}
              config={localConfig}
              onChangeConfig={persistConfig}
              onInCountChange={(next) =>
                onSetParameter(component.name, 'anzXIN', clampInputTerminalCount(next))
              }
              onOutCountChange={(next) =>
                onSetParameter(component.name, 'anzYOUT', clampOutputTerminalCount(next))
              }
              onSetLabel={
                onSetLabel ? (name, side, idx, label) => onSetLabel(name, side, idx, label) : undefined
              }
            />
          </div>

          <div className="sim-config-section">
            <div className="script-side-panel-title">⏱ Periodic Tasks &amp; Triggers</div>
            <ControlBlockTasksEditor
              config={localConfig}
              inCount={inCount}
              inPortNames={inPortNames}
              allComponents={allComponents}
              availableSignals={availableSignals}
              onChangeConfig={persistConfig}
            />
          </div>
        </div>
      </div>
    </div>
  );
}
