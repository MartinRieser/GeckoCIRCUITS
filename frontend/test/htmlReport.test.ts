import { describe, expect, it } from 'vitest';
import { generateEngineeringReportHtml } from '../src/tools/htmlReport';
import type { EditorComponent, EditorWire } from '../src/model/types';

const comps: EditorComponent[] = [
  {
    type: 1,
    name: 'R.1',
    family: 'LK',
    position: [10, 10],
    orientation: 502,
    parameters: { param0: 10 },
    inputLabels: [],
    outputLabels: [],
  },
];

const wires: EditorWire[] = [
  { index: 0, type: 'LK', label: 'v_out', points: [[0, 0], [5, 0]] },
];

const results = {
  time: [0, 1e-3, 2e-3, 3e-3],
  'V(v_out)': [0, 12, 12, 12],
  'V(R.1)': [0, 12, 12, 12],
  'I(R.1)': [0, 1.2, 1.2, 1.2],
};

describe('One-Click HTML Engineering Report Generator', () => {
  it('generates self-contained printable HTML5 report with escaped strings, SVG plots, and print CSS', () => {
    const html = generateEngineeringReportHtml({
      circuitName: 'Buck <Test> & "Report".ipes',
      generatedAt: '2026-12-18T12:00:00Z',
      tEndStr: '3m',
      dtStr: '1m',
      solver: 'backward-euler',
      status: 'COMPLETED',
      components: comps,
      wires,
      results,
      diagnostics: [
        {
          id: 'd1',
          severity: 'warning',
          category: 'timing',
          title: 'Coarse step',
          detail: 'Consider smaller dt.',
        },
      ],
      schematicSvg: '<svg class="sheet" width="100" height="100"><rect x="0" y="0" width="10" height="10" /></svg>',
    });

    expect(html.startsWith('<!doctype html>')).toBe(true);
    expect(html).toContain('@media print');
    expect(html).toContain('Buck &lt;Test&gt; &amp; &quot;Report&quot;.ipes');
    expect(html).not.toContain('Buck <Test>');
    expect(html).toContain('R.1');
    expect(html).toContain('V(v_out)');
    expect(html).toContain('<polyline');
    expect(html).toContain('Schematic Snapshot');
    expect(html).toContain('Power &amp; Energy Ledger');
    expect(html).toContain('Coarse step');
  });

  it('respects section include/exclude toggles and strips script tags from SVG snapshots', () => {
    const html = generateEngineeringReportHtml({
      circuitName: 'minimal.ipes',
      tEndStr: '1m',
      dtStr: '1u',
      solver: 'trapezoidal',
      components: comps,
      wires,
      results,
      schematicSvg: '<svg><script>alert(1)</script><rect width="5" height="5"/></svg>',
      includeSchematic: true,
      includeBom: false,
      includeWaveforms: false,
      includeEnergy: false,
      includeDiagnostics: false,
    });

    expect(html).not.toContain('<script>alert(1)</script>');
    expect(html).not.toContain('Bill of Materials');
    expect(html).not.toContain('Waveform Summary Metrics');
    expect(html).not.toContain('Power &amp; Energy Ledger');
    expect(html).not.toContain('Diagnostics &amp; Design Rule Checks');
  });
});
