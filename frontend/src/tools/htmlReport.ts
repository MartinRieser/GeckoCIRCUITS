/**
 * One-click standalone printable HTML5 Engineering Report generator.
 * Pure, self-contained HTML with embedded light print-friendly CSS and SVG plots.
 */
import type { EditorComponent, EditorWire, SimulationStatus } from '../model/types';
import type { DiagnosticItem } from '../model/validation';
import { formatEngineeringValue } from '../model/componentSchema';
import { computeSchematicOverlay } from '../canvas/schematicOverlay';
import { computePixelColumns, mapSimulationResults } from '../simulation/chartData';
import { channelColorByIndex } from '../simulation/traceColors';
import { formatSignificant } from '../simulation/axisFormat';
import { inferSignalUnit } from '../simulation/charts/useChartInteractions';

export interface EngineeringReportOptions {
  circuitName: string;
  generatedAt?: string;
  tEndStr: string;
  dtStr: string;
  solver: string;
  status?: SimulationStatus | null;
  components: EditorComponent[];
  wires: EditorWire[];
  results: Record<string, number[]> | null;
  diagnostics?: DiagnosticItem[];
  schematicSvg?: string | null;
  includeSchematic?: boolean;
  includeBom?: boolean;
  includeWaveforms?: boolean;
  includeEnergy?: boolean;
  includeDiagnostics?: boolean;
}

export function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function sanitizeSvgSnapshot(svg: string): string {
  const trimmed = svg.trim();
  if (!trimmed.startsWith('<svg')) return '';
  return trimmed.replace(/<script[\s\S]*?<\/script>/gi, '');
}

function formatParamsSummary(params: Record<string, number | string | boolean> | undefined): string {
  if (!params) return '—';
  const parts: string[] = [];
  for (const [k, v] of Object.entries(params)) {
    if (k.startsWith('_')) continue;
    parts.push(`${k}=${typeof v === 'number' ? formatEngineeringValue(v) : String(v)}`);
    if (parts.length >= 4) break;
  }
  return parts.length > 0 ? parts.join(', ') : '—';
}

function buildMiniWaveformSvg(time: number[], values: number[], color: string): string {
  const w = 320;
  const h = 64;
  if (time.length < 2 || values.length < 2) return '';
  const cols = computePixelColumns(time, values, time[0], time[time.length - 1], w);
  if (cols.length === 0) return '';
  let minV = Infinity;
  let maxV = -Infinity;
  for (const c of cols) {
    if (c.minV < minV) minV = c.minV;
    if (c.maxV > maxV) maxV = c.maxV;
  }
  const span = maxV - minV || 1;
  const pts: string[] = [];
  for (const c of cols) {
    const y1 = h - 4 - ((c.minV - minV) / span) * (h - 8);
    const y2 = h - 4 - ((c.maxV - minV) / span) * (h - 8);
    pts.push(`${c.x},${y1.toFixed(1)}`);
    if (Math.abs(y2 - y1) > 0.5) {
      pts.push(`${c.x},${y2.toFixed(1)}`);
    }
  }
  return `<svg width="${w}" height="${h}" viewBox="0 0 ${w} ${h}" class="wave-svg"><polyline fill="none" stroke="${escapeHtml(color)}" stroke-width="1.5" points="${pts.join(' ')}" /></svg>`;
}

export function generateEngineeringReportHtml(opts: EngineeringReportOptions): string {
  const {
    circuitName,
    generatedAt = new Date().toISOString(),
    tEndStr,
    dtStr,
    solver,
    status,
    components,
    wires,
    results,
    diagnostics = [],
    schematicSvg,
    includeSchematic = true,
    includeBom = true,
    includeWaveforms = true,
    includeEnergy = true,
    includeDiagnostics = true,
  } = opts;

  const title = escapeHtml(circuitName || 'Untitled Circuit');
  const chartData = mapSimulationResults(results);
  const overlay = computeSchematicOverlay(components, wires, results);

  const safeSvg = schematicSvg ? sanitizeSvgSnapshot(schematicSvg) : '';
  const schematicSection =
    includeSchematic && safeSvg
      ? `<section class="card"><h2>Schematic Snapshot</h2><div class="svg-wrap">${safeSvg}</div></section>`
      : '';

  const bomRows = components
    .filter((c) => !c.name.startsWith('__'))
    .map(
      (c) =>
        `<tr><td><strong>${escapeHtml(c.name)}</strong></td><td>${escapeHtml(c.family)}</td><td class="mono">${escapeHtml(formatParamsSummary(c.parameters))}</td></tr>`,
    )
    .join('');
  const bomSection = includeBom
    ? `<section class="card">
        <h2>Bill of Materials (${components.length} components, ${wires.length} wires)</h2>
        <table><thead><tr><th>Component</th><th>Family</th><th>Parameters</th></tr></thead>
        <tbody>${bomRows || '<tr><td colspan="3">No components in schematic.</td></tr>'}</tbody></table>
      </section>`
    : '';

  const waveSignals = chartData.signalNames.slice(0, 12);
  const waveRows = waveSignals
    .map((sig, i) => {
      const st = chartData.signalStats[sig];
      if (!st) return '';
      const unit = inferSignalUnit(sig);
      const color = channelColorByIndex(i, 'light');
      const plotSvg =
        i < 6 && results?.[sig]
          ? buildMiniWaveformSvg(chartData.timeArray, results[sig], color)
          : '';
      return `<tr>
        <td><span class="dot" style="background:${escapeHtml(color)}"></span><strong>${escapeHtml(sig)}</strong></td>
        <td class="mono">${escapeHtml(formatSignificant(st.min, unit, 4))}</td>
        <td class="mono">${escapeHtml(formatSignificant(st.max, unit, 4))}</td>
        <td class="mono">${escapeHtml(formatSignificant(st.pkpk, unit, 4))}</td>
        <td class="mono">${escapeHtml(formatSignificant(st.mean, unit, 4))}</td>
        <td class="mono">${escapeHtml(formatSignificant(st.rms, unit, 4))}</td>
        <td>${plotSvg}</td>
      </tr>`;
    })
    .join('');
  const waveformSection = includeWaveforms
    ? `<section class="card">
        <h2>Waveform Summary Metrics (${chartData.signalNames.length} signals, ${chartData.timeArray.length} samples)</h2>
        <table><thead><tr><th>Signal</th><th>Min</th><th>Max</th><th>Pk-Pk</th><th>Mean</th><th>RMS</th><th>Preview</th></tr></thead>
        <tbody>${waveRows || '<tr><td colspan="7">No simulation waveform results available.</td></tr>'}</tbody></table>
      </section>`
    : '';

  const ledger = overlay.energyLedger;
  const energyRows = ledger.entries
    .slice(0, 15)
    .map(
      (e) =>
        `<tr><td>${escapeHtml(e.name)}</td><td>${escapeHtml(e.kind)}</td><td class="mono">${escapeHtml(formatSignificant(e.powerW, 'W', 4))}</td></tr>`,
    )
    .join('');
  const energySection = includeEnergy
    ? `<section class="card">
        <h2>Power &amp; Energy Ledger</h2>
        <div class="kpi-grid">
          <div class="kpi"><div class="kpi-lbl">Total Input Power</div><div class="kpi-val">${escapeHtml(formatSignificant(ledger.totalInputW, 'W', 4))}</div></div>
          <div class="kpi"><div class="kpi-lbl">Total Output Power</div><div class="kpi-val">${escapeHtml(formatSignificant(ledger.totalOutputW, 'W', 4))}</div></div>
          <div class="kpi"><div class="kpi-lbl">Estimated Loss</div><div class="kpi-val">${escapeHtml(formatSignificant(ledger.totalLossW, 'W', 4))}</div></div>
          <div class="kpi"><div class="kpi-lbl">Efficiency</div><div class="kpi-val">${ledger.efficiencyPct !== null ? `${ledger.efficiencyPct.toFixed(2)}%` : 'N/A'}</div></div>
        </div>
        ${ledger.entries.length > 0 ? `<table><thead><tr><th>Element</th><th>Role</th><th>Avg Power</th></tr></thead><tbody>${energyRows}</tbody></table>` : ''}
      </section>`
    : '';

  const diagRows = diagnostics
    .map(
      (d) =>
        `<li class="diag-${escapeHtml(d.severity)}"><strong>[${escapeHtml(d.severity.toUpperCase())}] ${escapeHtml(d.title)}</strong> — ${escapeHtml(d.detail)}</li>`,
    )
    .join('');
  const diagSection = includeDiagnostics
    ? `<section class="card">
        <h2>Diagnostics &amp; Design Rule Checks (${diagnostics.length})</h2>
        ${diagnostics.length > 0 ? `<ul class="diag-list">${diagRows}</ul>` : '<p class="ok-msg">No DRC or solver warnings detected.</p>'}
      </section>`
    : '';

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>GeckoCIRCUITS Report — ${title}</title>
  <style>
    * { box-sizing: border-box; }
    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; color: #1e293b; background: #f8fafc; margin: 0; padding: 24px; line-height: 1.45; }
    .report-shell { max-width: 1080px; margin: 0 auto; display: flex; flex-direction: column; gap: 18px; }
    header.report-header { background: #0f172a; color: #f8fafc; padding: 20px 24px; border-radius: 10px; display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; }
    h1 { margin: 0 0 6px; font-size: 20px; }
    .meta { font-size: 12px; color: #cbd5e1; display: flex; flex-wrap: wrap; gap: 12px; }
    .card { background: #ffffff; border: 1px solid #e2e8f0; border-radius: 10px; padding: 16px 20px; break-inside: avoid; }
    h2 { margin: 0 0 12px; font-size: 15px; color: #0f172a; border-bottom: 1px solid #e2e8f0; padding-bottom: 6px; }
    table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
    th, td { text-align: left; padding: 7px 10px; border-bottom: 1px solid #f1f5f9; vertical-align: middle; }
    th { background: #f8fafc; color: #475569; font-weight: 600; }
    .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; }
    .dot { display: inline-block; width: 9px; height: 9px; border-radius: 50%; margin-right: 6px; }
    .kpi-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(170px, 1fr)); gap: 12px; margin-bottom: 12px; }
    .kpi { border: 1px solid #e2e8f0; border-radius: 8px; padding: 10px 12px; background: #f8fafc; }
    .kpi-lbl { font-size: 11px; color: #64748b; text-transform: uppercase; letter-spacing: 0.04em; }
    .kpi-val { font-size: 17px; font-weight: 700; color: #0f172a; margin-top: 2px; }
    .svg-wrap { overflow: hidden; border: 1px solid #e2e8f0; border-radius: 8px; padding: 8px; background: #ffffff; text-align: center; }
    .svg-wrap svg { max-width: 100%; height: auto; }
    .wave-svg { display: block; background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 4px; }
    .diag-list { margin: 0; padding-left: 18px; font-size: 12.5px; display: flex; flex-direction: column; gap: 6px; }
    .diag-error { color: #b91c1c; }
    .diag-warning { color: #b45309; }
    .diag-info { color: #1d4ed8; }
    .ok-msg { margin: 0; font-size: 12.5px; color: #15803d; font-weight: 600; }
    @media print {
      body { background: #ffffff; padding: 0; }
      header.report-header { background: #1e293b !important; -webkit-print-color-adjust: exact; print-color-adjust: exact; }
      .card { border-color: #cbd5e1; page-break-inside: avoid; }
    }
  </style>
</head>
<body>
  <div class="report-shell">
    <header class="report-header">
      <div>
        <h1>GeckoCIRCUITS Engineering Report: ${title}</h1>
        <div class="meta">
          <span>t<sub>end</sub>: ${escapeHtml(tEndStr)}</span>
          <span>Δt: ${escapeHtml(dtStr)}</span>
          <span>Solver: ${escapeHtml(solver)}</span>
          <span>Status: ${escapeHtml(status ?? 'READY')}</span>
        </div>
      </div>
      <div class="meta">Generated: ${escapeHtml(generatedAt)}</div>
    </header>
    ${schematicSection}
    ${bomSection}
    ${energySection}
    ${waveformSection}
    ${diagSection}
  </div>
</body>
</html>`;
}
