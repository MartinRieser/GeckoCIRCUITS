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

  it('sanitizes SVG XSS vectors and handles empty energy, flat DC waveforms, and >12 signal truncation', () => {
    const xssSvg = [
      '<svg width="10" height="10" onload="alert(1)">',
      '<foreignObject><div>bad</div></foreignObject>',
      '<a href="javascript:alert(2)"><rect width="4" height="4"/></a>',
      '<rect width="5" height="5" onclick="alert(3)"/>',
      '</svg><img src="x" onerror="alert(4)"/>',
    ].join('');

    const manySignals: Record<string, number[]> = {
      time: [0, 1e-3, 2e-3],
      V_flat_dc: [12, 12, 12],
    };
    for (let i = 1; i <= 14; i++) {
      manySignals[`V_sig_${i}`] = [i, i + 1, i + 2];
    }

    const html = generateEngineeringReportHtml({
      circuitName: 'Security & Edge Cases',
      tEndStr: '10ms',
      dtStr: '1us',
      solver: 'trapezoidal',
      components: comps,
      wires,
      results: manySignals,
      schematicSvg: xssSvg,
      includeSchematic: true,
      includeBom: true,
      includeWaveforms: true,
      includeEnergy: true,
      includeDiagnostics: true,
    });

    expect(html).not.toContain('onload');
    expect(html).not.toContain('onclick');
    expect(html).not.toContain('onerror');
    expect(html).not.toContain('foreignObject');
    expect(html).not.toContain('javascript:');
    expect(html).not.toContain('<img');
    expect(html).toContain('Showing 12 of 15 recorded signals.');
    // Flat DC mini-waveform centered vertically at y = 32.0
    expect(html).toContain('32.0');

    const emptyEnergyHtml = generateEngineeringReportHtml({
      circuitName: 'No Sim',
      tEndStr: '10ms',
      dtStr: '1us',
      solver: 'trapezoidal',
      components: comps,
      wires,
      results: null,
      includeSchematic: false,
      includeBom: false,
      includeWaveforms: false,
      includeEnergy: true,
      includeDiagnostics: false,
    });
    expect(emptyEnergyHtml).toContain(
      'No simulation results available. Run a simulation to compute power and efficiency metrics.',
    );
  });

  it('annotates apparent efficiency > 100% as transient and omits annotation for normal efficiency', () => {
    const energyComps: EditorComponent[] = [
      {
        type: 4,
        name: 'V_in',
        family: 'LK',
        position: [4, 10],
        orientation: 500,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
      {
        type: 1,
        name: 'R_load',
        family: 'LK',
        position: [12, 10],
        orientation: 500,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
    ];

    const transientHtml = generateEngineeringReportHtml({
      circuitName: 'Transient.ipes',
      tEndStr: '2m',
      dtStr: '1m',
      solver: 'trapezoidal',
      components: energyComps,
      wires: [],
      results: {
        time: [0, 1e-3, 2e-3],
        'V(V_in)': [10, 10, 10],
        'I(V_in)': [1, 1, 1],
        'V(R_load)': [10, 10, 10],
        'I(R_load)': [1.5, 1.5, 1.5],
      },
      includeSchematic: false,
      includeBom: false,
      includeWaveforms: false,
      includeEnergy: true,
      includeDiagnostics: false,
    });
    expect(transientHtml).toContain('150.00% <span class="trunc-note">(transient)</span>');

    const normalHtml = generateEngineeringReportHtml({
      circuitName: 'Steady.ipes',
      tEndStr: '2m',
      dtStr: '1m',
      solver: 'trapezoidal',
      components: energyComps,
      wires: [],
      results: {
        time: [0, 1e-3, 2e-3],
        'V(V_in)': [10, 10, 10],
        'I(V_in)': [1, 1, 1],
        'V(R_load)': [10, 10, 10],
        'I(R_load)': [0.9, 0.9, 0.9],
      },
      includeSchematic: false,
      includeBom: false,
      includeWaveforms: false,
      includeEnergy: true,
      includeDiagnostics: false,
    });
    expect(normalHtml).toContain('90.00%');
    expect(normalHtml).not.toContain('(transient)');
  });
});
