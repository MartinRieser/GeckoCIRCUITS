import React, { useMemo, useState } from 'react';
import {
  generateSampleIpmsmCsv,
  parseFemFluxMapCsv,
  toCanonicalGeckoCsv,
} from '../model/femFluxMap';

/** Props for {@link FemFluxMapModal}. */
interface FemFluxMapModalProps {
  /** Initial CSV text pre-loaded from the motor component (falls back to a sample IPMSM map). */
  initialCsv: string;
  /** Invoked with canonical `id,iq,psi_d,psi_q` CSV when the user applies the LUT. */
  onApply: (canonicalCsv: string) => void;
  /** Invoked when the modal is dismissed without applying changes. */
  onClose: () => void;
}

const PLOT_W = 260;
const PLOT_H = 150;
const PAD = 24;

/** Lightweight inline SVG multi-slice plot of flux linkage curves. */
function FluxCurvePlot({
  title,
  xGrid,
  slices,
  color,
}: {
  title: string;
  xGrid: number[];
  slices: number[][];
  color: string;
}) {
  const xMin = xGrid[0];
  const xMax = xGrid[xGrid.length - 1];
  let yMin = Infinity;
  let yMax = -Infinity;
  for (const s of slices) {
    for (const y of s) {
      yMin = Math.min(yMin, y);
      yMax = Math.max(yMax, y);
    }
  }
  if (!Number.isFinite(yMin) || yMax <= yMin) {
    yMin = -1;
    yMax = 1;
  }
  const mapX = (x: number) => PAD + ((x - xMin) / Math.max(1e-9, xMax - xMin)) * (PLOT_W - 2 * PAD);
  const mapY = (y: number) => PLOT_H - PAD - ((y - yMin) / Math.max(1e-9, yMax - yMin)) * (PLOT_H - 2 * PAD);

  return (
    <svg width={PLOT_W} height={PLOT_H} style={{ background: 'rgba(0,0,0,0.2)', borderRadius: 4 }}>
      <text x={PLOT_W / 2} y={14} textAnchor="middle" fill="currentColor" fontSize={11} fontWeight="bold">
        {title}
      </text>
      <line x1={PAD} y1={PLOT_H - PAD} x2={PLOT_W - PAD} y2={PLOT_H - PAD} stroke="#64748b" strokeWidth={1} />
      <line x1={PAD} y1={PAD} x2={PAD} y2={PLOT_H - PAD} stroke="#64748b" strokeWidth={1} />
      {slices.map((s, idx) => {
        const d = s
          .map((y, i) => `${i === 0 ? 'M' : 'L'} ${mapX(xGrid[i]).toFixed(1)} ${mapY(y).toFixed(1)}`)
          .join(' ');
        const opacity = 0.4 + 0.6 * (idx / Math.max(1, slices.length - 1));
        return <path key={idx} d={d} fill="none" stroke={color} strokeWidth={1.6} opacity={opacity} />;
      })}
      <text x={PAD} y={PLOT_H - 6} fill="#94a3b8" fontSize={9}>
        {xMin.toFixed(0)} A
      </text>
      <text x={PLOT_W - PAD} y={PLOT_H - 6} textAnchor="end" fill="#94a3b8" fontSize={9}>
        {xMax.toFixed(0)} A
      </text>
    </svg>
  );
}

/** Modal wizard for importing, validating, and previewing 2D FEM flux/inductance maps. */
export const FemFluxMapModal: React.FC<FemFluxMapModalProps> = ({ initialCsv, onApply, onClose }) => {
  const [csvText, setCsvText] = useState(initialCsv || generateSampleIpmsmCsv());
  const parsed = useMemo(() => parseFemFluxMapCsv(csvText), [csvText]);

  const handleFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setCsvText(await file.text());
  };

  return (
    <div
      className="modal-backdrop"
      style={{
        position: 'fixed',
        inset: 0,
        background: 'rgba(0,0,0,0.6)',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        zIndex: 2000,
      }}
      data-testid="fem-flux-modal"
    >
      <div
        className="modal-panel"
        style={{
          background: '#1e293b',
          color: '#e2e8f0',
          borderRadius: 8,
          padding: 16,
          width: 620,
          maxWidth: '95vw',
          maxHeight: '90vh',
          overflowY: 'auto',
          border: '1px solid #334155',
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
          <h3 style={{ margin: 0, fontSize: 15 }}>FEM Flux-Map Import &amp; Preview</h3>
          <button type="button" className="btn-secondary" onClick={onClose}>Close</button>
        </div>

        <div style={{ display: 'flex', gap: 8, marginBottom: 8, alignItems: 'center', flexWrap: 'wrap' }}>
          <label className="btn-secondary" style={{ fontSize: 12, padding: '4px 10px', cursor: 'pointer' }}>
            Load CSV / DAT
            <input type="file" accept=".csv,.txt,.dat" hidden onChange={handleFile} />
          </label>
          <button
            type="button"
            className="btn-secondary"
            style={{ fontSize: 12, padding: '4px 10px' }}
            onClick={() => setCsvText(generateSampleIpmsmCsv())}
          >
            Load Sample IPMSM
          </button>
          <span style={{ fontSize: 11, color: '#94a3b8' }}>
            Supports Standard, FEMM (;), Elmer &amp; ANSYS Maxwell headers
          </span>
        </div>

        <textarea
          value={csvText}
          onChange={(e) => setCsvText(e.target.value)}
          rows={6}
          style={{
            width: '100%',
            fontFamily: 'monospace',
            fontSize: 11,
            background: '#0f172a',
            color: '#e2e8f0',
            border: '1px solid #334155',
            borderRadius: 4,
            padding: 8,
            boxSizing: 'border-box',
          }}
        />

        <div style={{ marginTop: 10, fontSize: 12 }}>
          {parsed.data ? (
            <div style={{ display: 'flex', gap: 12, flexWrap: 'wrap', marginBottom: 8 }}>
              <span>Grid: <strong>{parsed.data.idGrid.length}×{parsed.data.iqGrid.length}</strong></span>
              <span>Format: <strong>{parsed.data.detectedFormat}</strong></span>
              <span style={{ color: parsed.monotonicD ? '#4ade80' : '#f87171' }}>
                dψd/did {parsed.monotonicD ? '✓' : '✗'} ({(parsed.minLd * 1e3).toFixed(2)}–{(parsed.maxLd * 1e3).toFixed(2)} mH)
              </span>
              <span style={{ color: parsed.monotonicQ ? '#4ade80' : '#f87171' }}>
                dψq/diq {parsed.monotonicQ ? '✓' : '✗'} ({(parsed.minLq * 1e3).toFixed(2)}–{(parsed.maxLq * 1e3).toFixed(2)} mH)
              </span>
            </div>
          ) : null}
          {parsed.warnings.map((w, i) => (
            <div key={i} style={{ color: '#fbbf24', fontSize: 11 }}>⚠ {w}</div>
          ))}
        </div>

        {parsed.data && (
          <div style={{ display: 'flex', gap: 12, marginTop: 10, flexWrap: 'wrap', justifyContent: 'center' }}>
            <FluxCurvePlot
              title="ψ_d(i_d) slices"
              xGrid={parsed.data.idGrid}
              slices={parsed.data.iqGrid.map((_, j) => parsed.data!.idGrid.map((__, i) => parsed.data!.psiD[i][j]))}
              color="#38bdf8"
            />
            <FluxCurvePlot
              title="ψ_q(i_q) slices"
              xGrid={parsed.data.iqGrid}
              slices={parsed.data.idGrid.map((_, i) => parsed.data!.psiQ[i])}
              color="#f59e0b"
            />
          </div>
        )}

        <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 14 }}>
          <button type="button" className="btn-secondary" onClick={onClose}>Cancel</button>
          <button
            type="button"
            className="btn-primary"
            disabled={!parsed.data || !parsed.valid}
            onClick={() => {
              if (parsed.data && parsed.valid) {
                onApply(toCanonicalGeckoCsv(parsed.data));
                onClose();
              }
            }}
          >
            Apply LUT to Motor
          </button>
        </div>
      </div>
    </div>
  );
};
