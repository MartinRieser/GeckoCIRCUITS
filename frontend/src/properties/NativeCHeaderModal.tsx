import React, { useMemo, useState } from 'react';
import { generateNativeCHeader } from '../model/nativeCHeaderGen';

/** Props for {@link NativeCHeaderModal}. */
interface NativeCHeaderModalProps {
  /** Schematic block name used for the generated `*_pins.h` filename and guard. */
  blockName: string;
  /** Ordered input pin labels mapped to `GECKO_IN_*` macros. */
  inputLabels: string[];
  /** Ordered output pin labels mapped to `GECKO_OUT_*` macros. */
  outputLabels: string[];
  /** Fast ISR execution mode (`0`=every step, `1`=fixed Hz, `2`=external trigger). */
  execMode: number;
  /** Slow task scheduling mode (`0`=disabled, `>0`=enabled). */
  slowTaskMode: number;
  /** Invoked when the modal is closed. */
  onClose: () => void;
}

/** Modal displaying the generated `*_pins.h` C header and C99 starter code for a NativeC block. */
export const NativeCHeaderModal: React.FC<NativeCHeaderModalProps> = ({
  blockName,
  inputLabels,
  outputLabels,
  execMode,
  slowTaskMode,
  onClose,
}) => {
  const [copied, setCopied] = useState<'header' | 'skeleton' | null>(null);
  const result = useMemo(
    () => generateNativeCHeader({ blockName, inputLabels, outputLabels, execMode, slowTaskMode }),
    [blockName, inputLabels, outputLabels, execMode, slowTaskMode],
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

  const downloadHeader = () => {
    const blob = new Blob([result.headerCode], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = result.headerFilename;
    a.click();
    URL.revokeObjectURL(url);
  };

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
          width: 600,
          maxWidth: '95vw',
          maxHeight: '90vh',
          overflowY: 'auto',
          border: '1px solid #334155',
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
          <h3 style={{ margin: 0, fontSize: 15 }}>C Header Generator — {result.headerFilename}</h3>
          <button type="button" className="btn-secondary" onClick={onClose}>Close</button>
        </div>

        <pre
          style={{
            background: '#0f172a',
            padding: 10,
            borderRadius: 4,
            fontSize: 11,
            overflowX: 'auto',
            border: '1px solid #334155',
          }}
        >
          {result.headerCode}
        </pre>

        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginTop: 10 }}>
          <button type="button" className="btn-primary" onClick={() => copyText(result.headerCode, 'header')}>
            {copied === 'header' ? 'Copied .h!' : 'Copy .h'}
          </button>
          <button type="button" className="btn-secondary" onClick={downloadHeader}>
            Download {result.headerFilename}
          </button>
          <button type="button" className="btn-secondary" onClick={() => copyText(result.cSkeletonCode, 'skeleton')}>
            {copied === 'skeleton' ? 'Copied C99!' : 'Copy C99 Skeleton'}
          </button>
        </div>
      </div>
    </div>
  );
};
