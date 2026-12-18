/**
 * Export Engineering Report modal allowing section selection and one-click
 * standalone printable HTML5 report download.
 */
import { useState } from 'react';
import type { EditorComponent, EditorWire, SimulationStatus } from '../model/types';
import type { DiagnosticItem } from '../model/validation';
import { generateEngineeringReportHtml } from '../tools/htmlReport';

export interface ReportModalProps {
  isOpen: boolean;
  onClose: () => void;
  circuitName: string;
  tEndStr: string;
  dtStr: string;
  solver: string;
  status?: SimulationStatus | null;
  components: EditorComponent[];
  wires: EditorWire[];
  results: Record<string, number[]> | null;
  diagnostics: DiagnosticItem[];
  getSchematicSvg?: () => string | null;
}

export function ReportModal({
  isOpen,
  onClose,
  circuitName,
  tEndStr,
  dtStr,
  solver,
  status,
  components,
  wires,
  results,
  diagnostics,
  getSchematicSvg,
}: ReportModalProps) {
  const [includeSchematic, setIncludeSchematic] = useState(true);
  const [includeBom, setIncludeBom] = useState(true);
  const [includeWaveforms, setIncludeWaveforms] = useState(true);
  const [includeEnergy, setIncludeEnergy] = useState(true);
  const [includeDiagnostics, setIncludeDiagnostics] = useState(true);

  if (!isOpen) return null;

  const signalCount = results ? Math.max(0, Object.keys(results).filter((k) => k !== 'time').length) : 0;

  const handleExport = () => {
    const html = generateEngineeringReportHtml({
      circuitName,
      tEndStr,
      dtStr,
      solver,
      status,
      components,
      wires,
      results,
      diagnostics,
      schematicSvg: includeSchematic ? (getSchematicSvg?.() ?? null) : null,
      includeSchematic,
      includeBom,
      includeWaveforms,
      includeEnergy,
      includeDiagnostics,
    });
    const base = (circuitName || 'circuit').replace(/\.(ipes|txt)$/i, '');
    const blob = new Blob([html], { type: 'text/html;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${base}-report.html`;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
    onClose();
  };

  return (
    <div
      className="modal-backdrop"
      onClick={onClose}
      onKeyDown={(e) => {
        if (e.key === 'Escape') onClose();
      }}
      role="presentation"
    >
      <div
        className="modal-card report-modal"
        data-testid="report-modal"
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-labelledby="report-modal-title"
      >
        <div className="modal-header">
          <div className="modal-title-group">
            <h2 id="report-modal-title" className="modal-title">
              Export Engineering Report (.html)
            </h2>
          </div>
          <button type="button" className="modal-close-btn" onClick={onClose} aria-label="Close">
            ✕
          </button>
        </div>

        <div className="modal-body report-body">
          <p className="modal-field-hint">
            Circuit: <strong>{circuitName || 'Untitled'}</strong> · {components.length} components ·{' '}
            {signalCount} waveform signals · {diagnostics.length} diagnostics
          </p>

          <div className="report-sections-list">
            <label className="report-check-row">
              <input
                type="checkbox"
                checked={includeSchematic}
                onChange={(e) => setIncludeSchematic(e.target.checked)}
              />
              <span>Schematic Vector Snapshot (SVG)</span>
            </label>
            <label className="report-check-row">
              <input
                type="checkbox"
                checked={includeBom}
                onChange={(e) => setIncludeBom(e.target.checked)}
              />
              <span>Bill of Materials &amp; Parameters</span>
            </label>
            <label className="report-check-row">
              <input
                type="checkbox"
                checked={includeEnergy}
                onChange={(e) => setIncludeEnergy(e.target.checked)}
              />
              <span>Power &amp; Energy Loss Ledger</span>
            </label>
            <label className="report-check-row">
              <input
                type="checkbox"
                checked={includeWaveforms}
                onChange={(e) => setIncludeWaveforms(e.target.checked)}
              />
              <span>Waveform Metrics &amp; Inline SVG Previews</span>
            </label>
            <label className="report-check-row">
              <input
                type="checkbox"
                checked={includeDiagnostics}
                onChange={(e) => setIncludeDiagnostics(e.target.checked)}
              />
              <span>Diagnostics &amp; DRC Summary</span>
            </label>
          </div>
        </div>

        <div className="modal-footer">
          <button type="button" className="modal-btn secondary" onClick={onClose}>
            Cancel
          </button>
          <button
            type="button"
            className="modal-btn primary"
            data-testid="report-export-btn"
            onClick={handleExport}
          >
            Export HTML Report
          </button>
        </div>
      </div>
    </div>
  );
}
