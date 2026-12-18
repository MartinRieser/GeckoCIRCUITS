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

/** Options for {@link generateEngineeringReportHtml}. */
export interface EngineeringReportOptions {
  /** Circuit filename or title displayed in the report header. */
  circuitName: string;
  /** Optional ISO timestamp override for reproducible report generation. */
  generatedAt?: string;
  /** Formatted simulation stop time string. */
  tEndStr: string;
  /** Formatted simulation step size string. */
  dtStr: string;
  /** Active solver identifier. */
  solver: string;
  /** Latest simulation run status. */
  status?: SimulationStatus | null;
  /** Schematic components included in the BOM and energy ledger. */
  components: EditorComponent[];
  /** Schematic wires included in net/energy analysis. */
  wires: EditorWire[];
  /** Simulation time-series results, or null if no run has completed. */
  results: Record<string, number[]> | null;
  /** DRC / solver diagnostic items. */
  diagnostics?: DiagnosticItem[];
  /** Pre-captured SVG markup for the schematic snapshot section. */
  schematicSvg?: string | null;
  /** Include the Schematic Vector Snapshot section (default true). */
  includeSchematic?: boolean;
  /** Include the Bill of Materials section (default true). */
  includeBom?: boolean;
  /** Include the Waveform Summary Metrics section (default true). */
  includeWaveforms?: boolean;
  /** Include the Power & Energy Ledger section (default true). */
  includeEnergy?: boolean;
  /** Include the Diagnostics & DRC section (default true). */
  includeDiagnostics?: boolean;
}

function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

const ALLOWED_SVG_TAGS = new Set([
  'svg',
  'g',
  'path',
  'rect',
  'circle',
  'ellipse',
  'line',
  'polyline',
  'polygon',
  'text',
  'tspan',
  'defs',
  'pattern',
  'marker',
  'clippath',
  'lineargradient',
  'radialgradient',
  'stop',
  'title',
  'style',
]);

function isUnsafeUri(raw: string): boolean {
  const decoded = raw
    .replace(/&#x([0-9a-f]+);?/gi, (_, hex) => String.fromCharCode(parseInt(hex, 16)))
    .replace(/&#(\d+);?/g, (_, dec) => String.fromCharCode(parseInt(dec, 10)))
    .replace(/[\s\u0000-\u001f]+/g, '')
    .toLowerCase();
  return (
    decoded.startsWith('javascript:') ||
    decoded.startsWith('vbscript:') ||
    decoded.startsWith('data:text/html')
  );
}

function sanitizeSvgStyleText(css: string): string {
  return css
    .replace(/<\/style/gi, '')
    .replace(/@import\b[^;]*;?/gi, '')
    .replace(/expression\s*\(/gi, 'invalid(')
    .replace(/url\s*\(\s*['"]?\s*(?:javascript:|vbscript:|data:text\/html)/gi, 'url(#blocked');
}

function extractSingleSvgRoot(raw: string): string {
  const trimmed = raw.trim();
  const startMatch = /^<svg\b/i.exec(trimmed);
  if (!startMatch) return '';
  let depth = 0;
  const tagRe = /<\/?svg\b[^>]*>/gi;
  let match: RegExpExecArray | null;
  while ((match = tagRe.exec(trimmed)) !== null) {
    const token = match[0];
    if (token.startsWith('</')) {
      depth--;
      if (depth === 0) {
        return trimmed.slice(0, match.index + token.length);
      }
    } else if (!token.endsWith('/>')) {
      depth++;
    } else if (depth === 0) {
      return trimmed.slice(0, match.index + token.length);
    }
  }
  return '';
}

function sanitizeSvgSnapshot(svg: string): string {
  const rootOnly = extractSingleSvgRoot(svg);
  if (!rootOnly) return '';

  if (typeof DOMParser !== 'undefined') {
    try {
      const parser = new DOMParser();
      const doc = parser.parseFromString(rootOnly, 'image/svg+xml');
      const root = doc.documentElement;
      if (root && root.tagName.toLowerCase() === 'svg' && !doc.querySelector('parsererror')) {
        const cleanNode = (el: Element) => {
          for (const child of Array.from(el.children)) {
            if (!ALLOWED_SVG_TAGS.has(child.tagName.toLowerCase())) {
              child.remove();
              continue;
            }
            if (child.tagName.toLowerCase() === 'style') {
              child.textContent = sanitizeSvgStyleText(child.textContent ?? '');
            }
            cleanNode(child);
          }
          for (const attr of Array.from(el.attributes)) {
            const name = attr.name.toLowerCase();
            if (name.startsWith('on')) {
              el.removeAttribute(attr.name);
              continue;
            }
            if (
              (name === 'href' || name === 'xlink:href' || name === 'src' || name === 'action' || name === 'formaction') &&
              isUnsafeUri(attr.value)
            ) {
              el.removeAttribute(attr.name);
            }
          }
        };
        cleanNode(root);
        if (typeof XMLSerializer !== 'undefined') {
          return new XMLSerializer().serializeToString(root);
        }
        return root.outerHTML;
      }
    } catch {
      /* fall through to regex sanitizer */
    }
  }

  // Fallback deterministic sanitizer for non-DOM environments (e.g. Node unit tests)
  let cleaned = rootOnly;
  for (const tag of ['script', 'foreignObject', 'iframe', 'object', 'embed', 'animate', 'animateTransform', 'set']) {
    cleaned = cleaned.replace(new RegExp(`<${tag}\\b[\\s\\S]*?<\\/${tag}\\s*>`, 'gi'), '');
    cleaned = cleaned.replace(new RegExp(`<${tag}\\b[^>]*\\/?>`, 'gi'), '');
  }
  cleaned = cleaned.replace(/\s+on[a-z]+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)/gi, '');
  cleaned = cleaned.replace(
    /\s+(?:xlink:href|href|src|action|formaction)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))/gi,
    (full, dq, sq, uq) => {
      const val = String(dq ?? sq ?? uq ?? '');
      return isUnsafeUri(val) ? '' : full;
    },
  );
  return cleaned;
}

/**
 * Clones the live schematic `<svg class="sheet">` DOM node into a clean,
 * standalone, print-friendly light-mode SVG snapshot with hit-areas/editor
 * overlays stripped, a `viewBox` guaranteed, and inline CSS rules embedded.
 */
export function captureSchematicSvgSnapshot(svgEl: SVGSVGElement | null | undefined): string | null {
  if (!svgEl) return null;
  const clone = svgEl.cloneNode(true) as SVGSVGElement;

  const stripSelectors = [
    '.component-hit-area',
    '.terminal-hit',
    '.wire-hit',
    '.wire-endpoint-handle',
    '.marquee-rect',
    '.rubber-band',
    '.ghost',
    '.wire-draft',
    '.align-guide',
    '.ai-edit-pulse-box',
    '.canvas-selection-box',
    '#grid-dots',
  ];
  for (const sel of stripSelectors) {
    clone.querySelectorAll(sel).forEach((el) => el.remove());
  }

  const w = Number(clone.getAttribute('width')) || Math.round(svgEl.getBoundingClientRect().width) || 1200;
  const h = Number(clone.getAttribute('height')) || Math.round(svgEl.getBoundingClientRect().height) || 800;
  if (!clone.getAttribute('viewBox')) {
    clone.setAttribute('viewBox', `0 0 ${w} ${h}`);
  }
  clone.removeAttribute('style');

  // Clear grid pattern background fill so report snapshot sits on crisp white
  const firstRect = clone.querySelector(':scope > rect');
  if (firstRect) {
    firstRect.setAttribute('fill', '#ffffff');
    firstRect.removeAttribute('style');
  }

  const styleEl = clone.ownerDocument.createElementNS('http://www.w3.org/2000/svg', 'style');
  styleEl.textContent = [
    'svg { --bg: #ffffff; --text: #0f172a; --text-dim: #475569; --accent: #0284c7; --wire: #0284c7; --color-lk: #0284c7; --color-control: #16a34a; --color-therm: #ea580c; --warning: #d97706; background: #ffffff; }',
    '.wire { fill: none; stroke: #0284c7; stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }',
    '.wire.wire-CONTROL { stroke: #16a34a; }',
    '.wire.wire-THERM, .wire.wire-THERMAL { stroke: #ea580c; }',
    '.wire-casing { fill: none; stroke: #ffffff; stroke-width: 4.5; stroke-linecap: round; stroke-linejoin: round; }',
    '.component line, .component path, .component rect, .component circle, .component polygon, .component polyline { stroke: #0f172a; }',
    '.component text, text { fill: #0f172a; font-family: system-ui, -apple-system, sans-serif; }',
    '.terminal { fill: #0284c7; }',
    '.junction-dot { fill: #0f172a; stroke: #ffffff; stroke-width: 1; }',
    '.node-label-bg { fill: #f1f5f9; stroke: #94a3b8; }',
    '.readout-pill-bg { fill: #f8fafc; stroke: #cbd5e1; }',
    '.energy-flow-band { stroke: rgba(2, 132, 199, 0.28); }',
  ].join('\n');
  clone.insertBefore(styleEl, clone.firstChild);

  return new XMLSerializer().serializeToString(clone);
}

function formatParamsSummary(params: Record<string, number | string | boolean> | undefined): {
  text: string;
  truncatedCount: number;
} {
  if (!params) return { text: '—', truncatedCount: 0 };
  const entries = Object.entries(params).filter(([k]) => !k.startsWith('_'));
  if (entries.length === 0) return { text: '—', truncatedCount: 0 };
  const shown = entries
    .slice(0, 4)
    .map(([k, v]) => `${k}=${typeof v === 'number' ? formatEngineeringValue(v) : String(v)}`);
  return {
    text: shown.join(', '),
    truncatedCount: Math.max(0, entries.length - 4),
  };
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
  const span = maxV - minV;
  const pts: string[] = [];
  if (span === 0) {
    const yMid = (h / 2).toFixed(1);
    for (const c of cols) {
      pts.push(`${c.x},${yMid}`);
    }
  } else {
    for (const c of cols) {
      const y1 = h - 4 - ((c.minV - minV) / span) * (h - 8);
      const y2 = h - 4 - ((c.maxV - minV) / span) * (h - 8);
      pts.push(`${c.x},${y1.toFixed(1)}`);
      if (Math.abs(y2 - y1) > 0.5) {
        pts.push(`${c.x},${y2.toFixed(1)}`);
      }
    }
  }
  return `<svg width="${w}" height="${h}" viewBox="0 0 ${w} ${h}" class="wave-svg"><polyline fill="none" stroke="${escapeHtml(color)}" stroke-width="1.5" points="${pts.join(' ')}" /></svg>`;
}

/**
 * Generates a standalone printable HTML5 engineering report containing optional
 * schematic snapshot, BOM, energy ledger, waveform metrics/sparklines, and DRC diagnostics.
 */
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
  const schematicSection = includeSchematic
    ? safeSvg
      ? `<section class="card"><h2>Schematic Snapshot</h2><div class="svg-wrap">${safeSvg}</div></section>`
      : `<section class="card"><h2>Schematic Snapshot</h2><p class="empty-note">Schematic SVG snapshot was not available during export.</p></section>`
    : '';

  const visibleComponents = components.filter((c) => !c.name.startsWith('__'));
  const bomRows = visibleComponents
    .map((c) => {
      const p = formatParamsSummary(c.parameters);
      const suffix = p.truncatedCount > 0 ? ` <span class="trunc-note">(+${p.truncatedCount} more)</span>` : '';
      return `<tr><td><strong>${escapeHtml(c.name)}</strong></td><td>${escapeHtml(c.family)}</td><td class="mono">${escapeHtml(p.text)}${suffix}</td></tr>`;
    })
    .join('');
  const bomSection = includeBom
    ? `<section class="card">
        <h2>Bill of Materials (${visibleComponents.length} components, ${wires.length} wires)</h2>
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
          : i >= 6
            ? '<span class="trunc-note">Preview omitted (top 6 shown)</span>'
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
  const waveTruncNote =
    chartData.signalNames.length > 12
      ? `<p class="trunc-note">Showing 12 of ${chartData.signalNames.length} recorded signals.</p>`
      : '';
  const waveformSection = includeWaveforms
    ? `<section class="card">
        <h2>Waveform Summary Metrics (${chartData.signalNames.length} signals, ${chartData.timeArray.length} samples)</h2>
        <table><thead><tr><th>Signal</th><th>Min</th><th>Max</th><th>Pk-Pk</th><th>Mean</th><th>RMS</th><th>Preview</th></tr></thead>
        <tbody>${waveRows || '<tr><td colspan="7">No simulation waveform results available.</td></tr>'}</tbody></table>
        ${waveTruncNote}
      </section>`
    : '';

  const ledger = overlay.energyLedger;
  const hasSimResults = Boolean(results && Object.keys(results).length > 0);
  const energyRows = ledger.entries
    .slice(0, 15)
    .map(
      (e) =>
        `<tr><td>${escapeHtml(e.name)}</td><td>${escapeHtml(e.kind)}</td><td class="mono">${escapeHtml(formatSignificant(e.powerW, 'W', 4))}</td></tr>`,
    )
    .join('');
  const energyTruncNote =
    ledger.entries.length > 15
      ? `<p class="trunc-note">Showing 15 of ${ledger.entries.length} energy ledger entries.</p>`
      : '';
  const energySection = includeEnergy
    ? `<section class="card">
        <h2>Power &amp; Energy Ledger</h2>
        ${
          !hasSimResults
            ? '<p class="empty-note">No simulation results available. Run a simulation to compute power and efficiency metrics.</p>'
            : `<div class="kpi-grid">
          <div class="kpi"><div class="kpi-lbl">Total Input Power</div><div class="kpi-val">${escapeHtml(formatSignificant(ledger.totalInputW, 'W', 4))}</div></div>
          <div class="kpi"><div class="kpi-lbl">Total Output Power</div><div class="kpi-val">${escapeHtml(formatSignificant(ledger.totalOutputW, 'W', 4))}</div></div>
          <div class="kpi"><div class="kpi-lbl">Estimated Loss</div><div class="kpi-val">${escapeHtml(formatSignificant(ledger.totalLossW, 'W', 4))}</div></div>
          <div class="kpi"><div class="kpi-lbl">Efficiency</div><div class="kpi-val">${ledger.efficiencyPct !== null ? `${ledger.efficiencyPct.toFixed(2)}%${ledger.isTransientEfficiency ? ' <span class="trunc-note">(transient)</span>' : ''}` : 'N/A'}</div></div>
        </div>
        ${ledger.entries.length > 0 ? `<table><thead><tr><th>Element</th><th>Role</th><th>Avg Power</th></tr></thead><tbody>${energyRows}</tbody></table>${energyTruncNote}` : ''}`
        }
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
    .empty-note, .trunc-note { margin: 6px 0 0; font-size: 11.5px; color: #64748b; font-style: italic; }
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
