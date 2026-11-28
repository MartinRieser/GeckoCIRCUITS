// @vitest-environment jsdom
import { describe, expect, it, afterEach, vi } from 'vitest';
import { render, screen, fireEvent, cleanup, renderHook } from '@testing-library/react';
import { ScopeViewTab, sampleIndexAt, inferSignalUnit } from '../src/simulation/ScopeViewTab';
import { SimulationPropertiesPanel } from '../src/properties/SimulationPropertiesPanel';
import { useScopeController } from '../src/simulation/useScopeController';
import type { EditorComponent } from '../src/model/types';

afterEach(() => {
  cleanup();
});

describe('Oscilloscope GUI & Controls', () => {
  const dummyComponents: EditorComponent[] = [
    {
      type: 1003,
      name: 'SCOPE.1',
      family: 'SCOPE',
      position: [100, 100],
      orientation: 0,
      parameters: {},
      inputLabels: ['V_out', 'I_L'],
      outputLabels: [],
    },
  ];

  const dummyResults = {
    time: [0, 1e-4, 2e-4, 3e-4, 4e-4, 5e-4, 6e-4, 7e-4, 8e-4, 9e-4, 1e-3],
    V_out: [0, 50, 100, 150, 200, 250, 200, 150, 100, 50, 0],
    I_L: [0, 1, 2, 3, 4, 5, 4, 3, 2, 1, 0],
  };

  it('renders empty state when results are null', () => {
    render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={dummyComponents}
        results={null}
        displayLayout="overlay"
      />,
    );
    expect(screen.getByText(/No simulation data available/i)).toBeDefined();
  });

  it('renders clean DSO oscilloscope display with OSD and no top control clutter', () => {
    const { container } = render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={dummyComponents}
        results={dummyResults}
        displayLayout="overlay"
      />,
    );

    // OSD top bar is present
    expect(container.querySelector('.dso-screen-osd')).not.toBeNull();
    expect(screen.getAllByText('AUTO').length).toBeGreaterThanOrEqual(1);

    // Timebase readout in controls bar (Row 2)
    expect(screen.getByTestId('scope-controls-row').textContent).toContain('/div');

    // Channel tags in OSD
    expect(container.querySelector('.dso-screen-osd')?.textContent).toContain('V_out');
    expect(container.querySelector('.dso-screen-osd')?.textContent).toContain('I_L');

    // Quick-measure bar at bottom
    expect(container.querySelector('.dso-quick-measure-bar')).not.toBeNull();

    // No duplicate top control deck
    expect(container.querySelector('.dso-control-deck')).toBeNull();

    // No floating HUD by default
    expect(container.querySelector('.dso-screen-cursor-hud')).toBeNull();
  });

  it('switches flat Scope views (Curves, Metrics, FFT, Losses) and hides chart controls on non-curve tabs', () => {
    const { container } = render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={dummyComponents}
        results={dummyResults}
        displayLayout="overlay"
      />,
    );

    const switcher = screen.getByTestId('scope-view-switcher');
    expect(switcher).toBeDefined();

    // Initially on Curves: chart controls row and waveform SVG visible
    expect(screen.getByTestId('scope-controls-row')).toBeDefined();
    expect(container.querySelector('.full-waveform-svg')).not.toBeNull();
    expect(screen.queryByTestId('scope-flat-metrics')).toBeNull();

    // Switch to Metrics
    fireEvent.click(screen.getByTestId('scope-view-tab-metrics'));
    expect(screen.getByTestId('scope-flat-metrics')).toBeDefined();
    expect(screen.getByText('Signal Trace')).toBeDefined();
    expect(screen.queryByTestId('scope-controls-row')).toBeNull();
    expect(container.querySelector('.full-waveform-svg')).toBeNull();

    // Switch to FFT
    fireEvent.click(screen.getByTestId('scope-view-tab-fft'));
    expect(screen.getByTestId('scope-flat-fft')).toBeDefined();
    expect(screen.queryByTestId('scope-flat-metrics')).toBeNull();

    // Switch to Losses
    fireEvent.click(screen.getByTestId('scope-view-tab-losses'));
    expect(screen.getByTestId('scope-flat-losses')).toBeDefined();
    expect(screen.queryByTestId('scope-flat-fft')).toBeNull();

    // Switch back to Curves
    fireEvent.click(screen.getByTestId('scope-view-tab-curves'));
    expect(screen.getByTestId('scope-controls-row')).toBeDefined();
    expect(container.querySelector('.full-waveform-svg')).not.toBeNull();
  });

  it('aligns click cursor placement using getScreenCTM().inverse() when SVG is letterboxed/scaled', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: dummyComponents,
        selectedScope: 'SCOPE.1',
      }),
    );

    const { container } = render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={dummyComponents}
        results={dummyResults}
        displayLayout="overlay"
        scope={result.current}
      />,
    );

    const svg = container.querySelector('.full-waveform-svg') as SVGSVGElement | null;
    expect(svg).not.toBeNull();

    // Simulate a 2x scale + 100px horizontal letterbox offset via getScreenCTM:
    // screenX = 2 * svgX + 100 => inv(screenX) = (screenX - 100) / 2
    const mockMatrix = {
      a: 2,
      b: 0,
      c: 0,
      d: 2,
      e: 100,
      f: 0,
      inverse: () => ({ a: 0.5, b: 0, c: 0, d: 0.5, e: -50, f: 0 }),
    };
    (svg as unknown as { getScreenCTM: () => typeof mockMatrix }).getScreenCTM = () => mockMatrix;
    vi.spyOn(svg!, 'getBoundingClientRect').mockReturnValue({
      left: 0,
      top: 0,
      width: 2200,
      height: 960,
      right: 2200,
      bottom: 960,
      x: 0,
      y: 0,
      toJSON: () => {},
    });

    // Plot area in default 1000x480 viewBox: padLeft = 68, padRight = 24 -> plotW = 908.
    // Midpoint svgX = 68 + 908 / 2 = 522 -> screenX = 2 * 522 + 100 = 1144.
    // Raw bounding-rect mapping would give 1144/2200 * 1000 = 520, whereas CTM gives exact 522.
    // More starkly, test near start: svgX = 68 + 0.2 * 908 = 249.6 -> screenX = 2 * 249.6 + 100 = 599.2
    // Bounding rect would give (599.2/2200)*1000 = 272.36 (~22.5% -> idx 2), wait:
    // Let's test svgX = 68 + 0.1 * 908 = 158.8 (sample idx 1, t = 1e-4) -> screenX = 2 * 158.8 + 100 = 417.6
    // Bounding rect would give (417.6/2200)*1000 = 189.8 -> (189.8 - 68)/908 = 0.134 -> sample 1 or 2;
    // Test svgX = 68 + 0.8 * 908 = 794.4 (sample idx 8, t = 8e-4) -> screenX = 2 * 794.4 + 100 = 1688.8
    // CTM gives svgX = 794.4 -> t = 8e-4 -> exact index 8!
    fireEvent.click(svg!, { clientX: 1688.8, clientY: 200 });
    expect(result.current.cursorA).toBe(8);
  });

  it('renders oscilloscope controls in the right sidebar below simulation settings', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: dummyComponents,
        selectedScope: 'SCOPE.1',
      }),
    );

    const { container } = render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        components={dummyComponents}
        results={dummyResults}
        selectedScope="SCOPE.1"
        onSelectScope={() => {}}
        displayLayout="overlay"
        onDisplayLayoutChange={() => {}}
        scope={result.current}
        onRunSimulation={() => {}}
      />,
    );

    // Sidebar should contain Oscilloscope Controls section
    expect(container.querySelector('.sim-oszi-section')).not.toBeNull();
    expect(screen.getByText('Oscilloscope Controls')).toBeDefined();
    expect(screen.getByText('Horizontal (Timebase)')).toBeDefined();
    expect(screen.getByText('Vertical (Scale & Channels)')).toBeDefined();
    expect(screen.getByText('Cursors & Measurement')).toBeDefined();

    // Timebase readout and zoom buttons in sidebar
    expect(container.querySelector('.sim-oszi-badge')?.textContent).toContain('/div');
    expect(screen.getByText('Zoom +')).toBeDefined();
    expect(screen.getByText('Zoom −')).toBeDefined();
    expect(screen.getByText('⟲ Fit')).toBeDefined();

    // Channel toggles in sidebar
    const chBadges = container.querySelectorAll('.sim-channel-badge');
    expect(chBadges.length).toBe(2);
    expect(chBadges[0].textContent).toContain('V_out');
    expect(chBadges[1].textContent).toContain('I_L');
  });

  it('displays cursor measurements in the right sidebar when cursors are enabled', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: dummyComponents,
        selectedScope: 'SCOPE.1',
      }),
    );

    const { container, rerender } = render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        components={dummyComponents}
        results={dummyResults}
        selectedScope="SCOPE.1"
        onSelectScope={() => {}}
        displayLayout="overlay"
        onDisplayLayoutChange={() => {}}
        scope={result.current}
        onRunSimulation={() => {}}
      />,
    );

    // Click "Cursors: OFF" button to turn ON cursors
    const cursorToggle = screen.getByText(/📍 Cursors:/i);
    fireEvent.click(cursorToggle);

    // Re-render with updated hook state
    rerender(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        components={dummyComponents}
        results={dummyResults}
        selectedScope="SCOPE.1"
        onSelectScope={() => {}}
        displayLayout="overlay"
        onDisplayLayoutChange={() => {}}
        scope={result.current}
        onRunSimulation={() => {}}
      />,
    );

    // The single cursor measurement card appears in the sidebar
    expect(container.querySelector('.sim-cursor-card')).not.toBeNull();
    expect(container.querySelector('.sim-cursor-time-grid')).not.toBeNull();
    expect(container.querySelector('.sim-cursor-delta-row')?.textContent).toContain('Δt:');
    expect(container.querySelector('.sim-cursor-delta-row')?.textContent).toContain('1/Δt:');

    // Channel delta measurements in single table
    expect(container.querySelector('.sim-cursor-table')?.textContent).toContain('V_out');
    expect(container.querySelector('.sim-cursor-table')?.textContent).toContain('I_L');
  });

  it('enables cursors and displays measurements in sidebar when user sets cursor on the plot', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: dummyComponents,
        selectedScope: 'SCOPE.1',
      }),
    );

    const { container, rerender } = render(
      <div>
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
          scope={result.current}
        />
        <SimulationPropertiesPanel
          circuitId="test-circuit"
          status={null}
          progress={0}
          components={dummyComponents}
          results={dummyResults}
          selectedScope="SCOPE.1"
          onSelectScope={() => {}}
          displayLayout="overlay"
          onDisplayLayoutChange={() => {}}
          scope={result.current}
          onRunSimulation={() => {}}
        />
      </div>,
    );

    // Initially cursors are OFF
    expect(result.current.cursorsEnabled).toBe(false);
    expect(screen.getByText('📍 Cursors: OFF')).toBeDefined();

    // Click SVG plot to place cursor
    const svg = container.querySelector('.full-waveform-svg');
    expect(svg).not.toBeNull();
    vi.spyOn(svg!, 'getBoundingClientRect').mockReturnValue({
      left: 0,
      top: 0,
      width: 1000,
      height: 480,
      right: 1000,
      bottom: 480,
      x: 0,
      y: 0,
      toJSON: () => {},
    });
    fireEvent.click(svg!, { clientX: 200, clientY: 200 });

    // Setting a cursor auto-enables cursors in the controller
    expect(result.current.cursorsEnabled).toBe(true);
    expect(result.current.cursorA).not.toBeNull();

    // Re-render and verify right sidebar shows Cursors: ON and measurements
    rerender(
      <div>
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
          scope={result.current}
        />
        <SimulationPropertiesPanel
          circuitId="test-circuit"
          status={null}
          progress={0}
          components={dummyComponents}
          results={dummyResults}
          selectedScope="SCOPE.1"
          onSelectScope={() => {}}
          displayLayout="overlay"
          onDisplayLayoutChange={() => {}}
          scope={result.current}
          onRunSimulation={() => {}}
        />
      </div>,
    );

    expect(screen.getByText('📍 Cursors: ON')).toBeDefined();
    expect(container.querySelector('.sim-cursor-card')).not.toBeNull();
  });

  it('renders clean waveform grid without confusing axis markers, using direct trace name badges', () => {
    const { container } = render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={dummyComponents}
        results={dummyResults}
        displayLayout="overlay"
      />,
    );

    // No confusing stacked channel markers or redundant zero arrow labels on the axis
    expect(container.querySelector('.channel-ground-marker')).toBeNull();
    expect(container.querySelector('.zero-ground-marker')).toBeNull();

    // Direct trace name badges with signal names exist on the waveform plot
    const traceBadges = container.querySelectorAll('.trace-end-badge');
    expect(traceBadges.length).toBe(2);
    const badgeTexts = Array.from(traceBadges).map((b) => b.querySelector('text')?.textContent?.trim());
    expect(badgeTexts).toContain('V_out');
    expect(badgeTexts).toContain('I_L');

    // Hovering over a trace badge highlights it
    fireEvent.mouseEnter(traceBadges[0]);
    expect(container.querySelector('.trace-end-badge.hovered')).not.toBeNull();
    fireEvent.mouseLeave(traceBadges[0]);
    expect(container.querySelector('.trace-end-badge.hovered')).toBeNull();
  });

  describe('sampleIndexAt', () => {
    const time = [0, 0.1, 0.2, 0.3, 0.4, 0.5];

    it('finds exact sample match', () => {
      expect(sampleIndexAt(time, 0.2)).toBe(2);
    });

    it('returns boundary indices when t is outside range', () => {
      expect(sampleIndexAt(time, -1.0)).toBe(0);
      expect(sampleIndexAt(time, 10.0)).toBe(5);
    });

    it('finds nearest sample in between timestamps', () => {
      expect(sampleIndexAt(time, 0.24)).toBe(3);
    });
  });

  describe('inferSignalUnit', () => {
    it('infers Volts for voltage signals', () => {
      expect(inferSignalUnit('V_out')).toBe('V');
      expect(inferSignalUnit('u_in')).toBe('V');
      expect(inferSignalUnit('probe_voltage')).toBe('V');
    });

    it('infers Amperes for current signals', () => {
      expect(inferSignalUnit('i_inductor')).toBe('A');
      expect(inferSignalUnit('current_shunt')).toBe('A');
      expect(inferSignalUnit('amp_meter')).toBe('A');
    });

    it('infers Watts for power signals', () => {
      expect(inferSignalUnit('Power_loss')).toBe('W');
      expect(inferSignalUnit('p_total')).toBe('W');
      expect(inferSignalUnit('watt_meter')).toBe('W');
    });

    it('infers degrees Celsius for temperature signals', () => {
      expect(inferSignalUnit('temperature_junction')).toBe('°C');
      expect(inferSignalUnit('th_heatsink')).toBe('°C');
      expect(inferSignalUnit('chip_c')).toBe('°C');
    });

    it('returns empty string for unrecognized signals', () => {
      expect(inferSignalUnit('duty_cycle')).toBe('');
      expect(inferSignalUnit('status_flag')).toBe('');
    });
  });

  describe('GraphRegister Mode in ScopeViewTab', () => {
    it('renders pre-simulation state with register name and runs simulation on button click', () => {
      const onRunSim = vi.fn();
      const reg = {
        id: 'osci_main',
        name: 'Osci Main View',
        numGraphs: 2 as const,
        signals: ['V(out)', 'I(L1)'],
        signalGraphs: { 'V(out)': 1 as const, 'I(L1)': 2 as const },
        hiddenSignals: [],
        yScaleMode: 'auto' as const,
        cursorsEnabled: false,
      };

      render(
        <ScopeViewTab
          selectedScope="osci_main"
          graphRegister={reg}
          components={dummyComponents}
          results={null}
          displayLayout="2-graphs"
          onRunSimulation={onRunSim}
        />,
      );

      // Check pre-sim screen renders
      expect(screen.getByTestId('scope-pre-sim-state')).not.toBeNull();
      expect(screen.getAllByText('Osci Main View').length).toBeGreaterThanOrEqual(2);
      expect(screen.getByText(/Configured for 2 signals across 2 graphs/i)).not.toBeNull();

      // Trigger run simulation button
      const runBtn = screen.getByRole('button', { name: /Run Simulation/i });
      expect(runBtn).not.toBeNull();
      fireEvent.click(runBtn);
      expect(onRunSim).toHaveBeenCalledTimes(1);
    });

    it('renders multi-graph layout switcher and updates numGraphs when clicked', () => {
      const onUpdateReg = vi.fn();
      const onLayoutChange = vi.fn();
      const reg = {
        id: 'osci_1',
        name: 'Osci 1',
        numGraphs: 1 as const,
        signals: ['V_out', 'V_in'],
        signalGraphs: {},
        hiddenSignals: [],
        yScaleMode: 'auto' as const,
        cursorsEnabled: false,
      };

      render(
        <ScopeViewTab
          selectedScope="osci_1"
          graphRegister={reg}
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
          onUpdateGraphRegister={onUpdateReg}
          onDisplayLayoutChange={onLayoutChange}
        />,
      );

      // Verify layout switcher buttons exist
      const btn3G = screen.getByRole('button', { name: /3 Graphs/i });
      expect(btn3G).not.toBeNull();
      fireEvent.click(btn3G);

      expect(onUpdateReg).toHaveBeenCalledWith({ numGraphs: 3 });
      expect(onLayoutChange).toHaveBeenCalledWith('3-graphs');
    });

    it('renders empty channel assignment state when GraphRegister has 0 signals even after simulation', () => {
      const reg = {
        id: 'osci_empty',
        name: 'Osci 2',
        numGraphs: 1 as const,
        signals: [],
        signalGraphs: {},
        hiddenSignals: [],
        yScaleMode: 'auto' as const,
        cursorsEnabled: false,
      };

      render(
        <ScopeViewTab
          selectedScope="Osci 2"
          graphRegister={reg}
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
        />,
      );

      expect(screen.getByTestId('scope-no-channels-state')).not.toBeNull();
      expect(screen.getByText(/No channels assigned to Osci 2/i)).not.toBeNull();
    });

    it('renders prominent simulation error banner and FAILED status pill when simulation fails', () => {
      const reg = {
        id: 'osci_1',
        name: 'Osci 1',
        numGraphs: 1 as const,
        signals: ['V_out', 'u_C'],
        signalGraphs: { V_out: 1 as const, u_C: 1 as const },
        hiddenSignals: [],
        yScaleMode: 'auto' as const,
        cursorsEnabled: false,
      };

      render(
        <ScopeViewTab
          selectedScope="Osci 1"
          graphRegister={reg}
          components={dummyComponents}
          results={null}
          displayLayout="overlay"
          status="FAILED"
          errorMessage="Simulation failed: Numerical instability of switch states at t=0.0"
          warnings={['DRC_PROBE_ERROR: Gate.1 target not found']}
        />,
      );

      const errorAlert = screen.getByTestId('scope-sim-error');
      expect(errorAlert).not.toBeNull();
      expect(errorAlert.textContent).toContain('Numerical instability of switch states at t=0.0');
      expect(errorAlert.textContent).toContain('DRC_PROBE_ERROR: Gate.1 target not found');
      expect(screen.getByText('FAILED')).not.toBeNull();
    });

    it('renders DRC warning banner and post-simulation empty-signal message when status is COMPLETED with warnings', () => {
      render(
        <ScopeViewTab
          selectedScope="all"
          components={dummyComponents}
          results={{ time: [0, 1e-4] }}
          displayLayout="overlay"
          status="COMPLETED"
          warnings={[
            "DRC_PROBE_ERROR: Gate 'GATE.1' references an unknown or non-switch power component",
            "DRC_PROBE_ERROR: Voltmeter 'VOLT.1' is not connected to any circuit node",
          ]}
        />,
      );

      const warningBanner = screen.getByTestId('scope-sim-warnings');
      expect(warningBanner).not.toBeNull();
      expect(warningBanner.textContent).toContain('Simulation Diagnostics (2 warnings)');
      expect(warningBanner.textContent).toContain("Gate 'GATE.1'");
      expect(warningBanner.textContent).toContain("Voltmeter 'VOLT.1'");
      expect(screen.getByText(/No Observable Signals Recorded/i)).not.toBeNull();
    });
  });
});


