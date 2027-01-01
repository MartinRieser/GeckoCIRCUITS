// @vitest-environment jsdom
import { describe, expect, it, afterEach, vi } from 'vitest';
import { render, screen, fireEvent, cleanup, renderHook, within, waitFor } from '@testing-library/react';
import { ScopeViewTab, sampleIndexAt, inferSignalUnit } from '../src/simulation/ScopeViewTab';
import * as chartData from '../src/simulation/chartData';
import {
  FullScreenMultiGraphChart,
  computeMultiGraphPadLeft,
} from '../src/simulation/charts/MultiGraphChart';
import { SimulationPropertiesPanel } from '../src/properties/SimulationPropertiesPanel';
import { ScopePropertiesPanel } from '../src/properties/ScopePropertiesPanel';
import { WaveformTooltip } from '../src/simulation/charts/WaveformTooltip';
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
    expect(screen.getByText('Fit')).toBeDefined();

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
    const cursorToggle = screen.getByText(/Cursors:/i);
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
    expect(screen.getByText('Cursors: OFF')).toBeDefined();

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

    expect(screen.getByText('Cursors: ON')).toBeDefined();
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

  describe('Interactive Chart Interactions (Overlay, Multi-Graph, Stacked) & Header Actions', () => {
    const mockSvgGeometry = (
      svg: SVGSVGElement,
      opts: { width?: number; height?: number; scale?: number; offsetX?: number } = {},
    ) => {
      const width = opts.width ?? 1000;
      const height = opts.height ?? 480;
      const scale = opts.scale ?? 1;
      const offsetX = opts.offsetX ?? 0;
      const matrix = {
        a: scale,
        b: 0,
        c: 0,
        d: scale,
        e: offsetX,
        f: 0,
        inverse: () => ({ a: 1 / scale, b: 0, c: 0, d: 1 / scale, e: -offsetX / scale, f: 0 }),
      };
      (svg as unknown as { getScreenCTM: () => typeof matrix }).getScreenCTM = () => matrix;
      vi.spyOn(svg, 'getBoundingClientRect').mockReturnValue({
        left: 0,
        top: 0,
        width: width * scale + offsetX * 2,
        height: height * scale,
        right: width * scale + offsetX * 2,
        bottom: height * scale,
        x: 0,
        y: 0,
        toJSON: () => {},
      });
    };

    it('supports hover crosshair, wheel zoom, pan, 2D drag zoom, cursor dragging, and context menu actions in Overlay mode', () => {
      const { result } = renderHook(() =>
        useScopeController({
          results: dummyResults,
          components: dummyComponents,
          selectedScope: 'SCOPE.1',
        }),
      );
      const onToggleSidebar = vi.fn();

      const { container, rerender } = render(
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
          scope={result.current}
          isSidebarOpen={true}
          onToggleSidebar={onToggleSidebar}
        />,
      );

      const syncOverlay = () =>
        rerender(
          <ScopeViewTab
            selectedScope="SCOPE.1"
            components={dummyComponents}
            results={dummyResults}
            displayLayout="overlay"
            scope={result.current}
            isSidebarOpen={true}
            onToggleSidebar={onToggleSidebar}
          />,
        );

      const svg = container.querySelector('.full-waveform-svg') as SVGSVGElement;
      expect(svg).not.toBeNull();
      mockSvgGeometry(svg, { scale: 2, offsetX: 50 });

      // Hover inside plot (svgX = 522 -> screenX = 2*522 + 50 = 1094) shows crosshair & tooltip
      fireEvent.mouseMove(svg, { clientX: 1094, clientY: 200 });
      expect(container.querySelector('.hover-crosshair')).not.toBeNull();
      expect(container.querySelector('.waveform-tooltip')).not.toBeNull();

      // Hover in left margin clears crosshair
      fireEvent.mouseMove(svg, { clientX: 60, clientY: 200 });
      expect(container.querySelector('.hover-crosshair')).toBeNull();
      fireEvent.mouseLeave(svg);

      // Wheel zoom zooms in around cursor anchor, then Fit resets
      fireEvent.wheel(svg, { clientX: 1094, clientY: 200, deltaY: -300 });
      expect(result.current.view).not.toBeNull();
      syncOverlay();
      fireEvent.click(screen.getByRole('button', { name: /Fit/i }));
      expect(result.current.view).toBeNull();
      syncOverlay();

      // 2D Box zoom via left-click drag
      fireEvent.pointerDown(svg, { button: 0, clientX: 500, clientY: 150 });
      fireEvent.pointerMove(window, { clientX: 1100, clientY: 350 });
      expect(container.textContent).toContain('2D Box Zoom');
      fireEvent.pointerUp(window);
      expect(result.current.view).not.toBeNull();
      expect(result.current.yView).not.toBeNull();
      syncOverlay();

      // Middle-click drag pans zoomed view
      const prevStart = result.current.view!.start;
      fireEvent.pointerDown(svg, { button: 1, clientX: 800, clientY: 200 });
      fireEvent.pointerMove(window, { clientX: 920, clientY: 200 });
      fireEvent.pointerUp(window);
      expect(result.current.view!.start).not.toBe(prevStart);
      syncOverlay();

      // Double-click resets zoom
      fireEvent.doubleClick(svg);
      expect(result.current.view).toBeNull();
      expect(result.current.yView).toBeNull();
      syncOverlay();

      // Enable cursors via header button and drag Cursor A & B handles
      fireEvent.click(screen.getByRole('button', { name: /Cursors/i }));
      expect(result.current.cursorsEnabled).toBe(true);
      syncOverlay();

      const handleA = container.querySelector('.cursor-handle-a') as Element;
      const handleB = container.querySelector('.cursor-handle-b') as Element;
      expect(handleA).not.toBeNull();
      expect(handleB).not.toBeNull();

      fireEvent.pointerDown(handleA, { clientX: 500, clientY: 20 });
      fireEvent.pointerMove(window, { clientX: 2 * (68 + 0.18 * 908) + 50, clientY: 20 });
      fireEvent.pointerUp(window);
      expect(result.current.cursorA).toBe(2);

      fireEvent.pointerDown(handleB, { clientX: 800, clientY: 20 });
      fireEvent.pointerMove(window, { clientX: 2 * (68 + 0.68 * 908) + 50, clientY: 20 });
      fireEvent.pointerUp(window);
      expect(result.current.cursorB).toBe(7);

      // Context menu: layout submenu, view toggles, CSV export, and Escape close
      const origCreateObjUrl = window.URL.createObjectURL;
      const origRevokeObjUrl = window.URL.revokeObjectURL;
      window.URL.createObjectURL = vi.fn(() => 'blob:mock-csv');
      window.URL.revokeObjectURL = vi.fn();
      try {
        fireEvent.contextMenu(svg, { clientX: 1094, clientY: 200 });
        expect(screen.getByTestId('scope-context-menu')).not.toBeNull();
        fireEvent.click(screen.getByText(/Export CSV/i));
        expect(window.URL.createObjectURL).toHaveBeenCalledTimes(1);

        fireEvent.contextMenu(svg, { clientX: 1094, clientY: 200 });
        fireEvent.click(screen.getByText(/Toggle FFT Spectrum/i));
        syncOverlay();
        expect(screen.getByTestId('scope-flat-fft')).not.toBeNull();

        fireEvent.click(screen.getByTestId('scope-view-tab-curves'));
        syncOverlay();
        fireEvent.contextMenu(svg, { clientX: 1094, clientY: 200 });
        fireEvent.keyDown(window, { key: 'Escape' });
        expect(screen.queryByTestId('scope-context-menu')).toBeNull();
      } finally {
        window.URL.createObjectURL = origCreateObjUrl;
        window.URL.revokeObjectURL = origRevokeObjUrl;
      }

      // Header channel pill toggle + Focus button
      const pill = container.querySelector('.dso-osd-channel-tag') as HTMLElement;
      fireEvent.click(pill);
      expect(result.current.hiddenSignals.V_out).toBe(true);
      fireEvent.click(screen.getByRole('button', { name: /Focus/i }));
      expect(onToggleSidebar).toHaveBeenCalledTimes(1);
    });

    it('renders Multi-Graph (2/3 graphs) with Auto-Group, CTM interactions, right-click pan, and drag zoom', () => {
      const reg = {
        id: 'osci_mg',
        name: 'Osci Multi',
        numGraphs: 3 as const,
        signals: ['V_out', 'I_L'],
        signalGraphs: { V_out: 1 as const, I_L: 2 as const },
        hiddenSignals: [],
        yScaleMode: 'auto' as const,
        cursorsEnabled: false,
      };
      const onUpdateReg = vi.fn();

      const { result } = renderHook(() =>
        useScopeController({
          results: dummyResults,
          components: dummyComponents,
          selectedScope: 'Osci Multi',
          graphRegister: reg,
          onUpdateGraphRegister: onUpdateReg,
        }),
      );

      const { container, rerender } = render(
        <ScopeViewTab
          selectedScope="Osci Multi"
          graphRegister={reg}
          onUpdateGraphRegister={onUpdateReg}
          components={dummyComponents}
          results={dummyResults}
          displayLayout="3-graphs"
          scope={result.current}
        />,
      );

      const syncMulti = () =>
        rerender(
          <ScopeViewTab
            selectedScope="Osci Multi"
            graphRegister={reg}
            onUpdateGraphRegister={onUpdateReg}
            components={dummyComponents}
            results={dummyResults}
            displayLayout="3-graphs"
            scope={result.current}
          />,
        );

      // 3 subplots + empty placeholder on Graph 3
      expect(container.querySelectorAll('.multi-graph-subplot').length).toBe(3);
      expect(container.textContent).toContain('(No traces in Graph 3)');

      // Auto-Group button routes signals
      fireEvent.click(screen.getByRole('button', { name: /Auto-Group/i }));
      expect(onUpdateReg).toHaveBeenCalledWith(
        expect.objectContaining({
          signalGraphs: expect.objectContaining({ V_out: 1, I_L: 2 }),
        }),
      );

      const svg = container.querySelector('.full-waveform-svg') as SVGSVGElement;
      const plotRect = container.querySelector('.waveform-plot-area') as SVGRectElement;
      const padLeft = Number(plotRect.getAttribute('x'));
      const plotW = Number(plotRect.getAttribute('width'));
      expect(padLeft).toBeGreaterThanOrEqual(96);
      mockSvgGeometry(svg, { scale: 2, offsetX: 40 });

      // Hover crosshair + tooltip
      fireEvent.mouseMove(svg, { clientX: 2 * (padLeft + 0.5 * plotW) + 40, clientY: 120 });
      expect(container.querySelector('.hover-crosshair')).not.toBeNull();
      fireEvent.mouseLeave(svg);

      // CTM click places cursor A at exact sample 6
      fireEvent.click(svg, { clientX: 2 * (padLeft + 0.58 * plotW) + 40, clientY: 120 });
      expect(result.current.cursorA).toBe(6);
      syncMulti();

      // Drag cursor handle A
      const handleA = container.querySelector('.cursor-handle-a') as Element;
      expect(handleA).not.toBeNull();
      fireEvent.pointerDown(handleA, { clientX: 1000, clientY: 10 });
      fireEvent.pointerMove(window, { clientX: 2 * (padLeft + 0.28 * plotW) + 40, clientY: 10 });
      fireEvent.pointerUp(window);
      expect(result.current.cursorA).toBe(3);
      syncMulti();

      // Left-click drag time zoom
      fireEvent.pointerDown(svg, { button: 0, clientX: 400, clientY: 100 });
      fireEvent.pointerMove(window, { clientX: 900, clientY: 100 });
      expect(container.textContent).toContain('Time Zoom');
      fireEvent.pointerUp(window);
      expect(result.current.view).not.toBeNull();
      syncMulti();

      // Right-click drag pan suppresses context menu
      const startBeforePan = result.current.view!.start;
      fireEvent.pointerDown(svg, { button: 2, clientX: 600, clientY: 100 });
      fireEvent.pointerMove(window, { clientX: 700, clientY: 100 });
      fireEvent.pointerUp(window);
      expect(result.current.view!.start).not.toBe(startBeforePan);
      fireEvent.contextMenu(svg, { clientX: 700, clientY: 100 });
      expect(screen.queryByTestId('scope-context-menu')).toBeNull();

      // Stationary right-click opens context menu
      fireEvent.contextMenu(svg, { clientX: 700, clientY: 100 });
      expect(screen.getByTestId('scope-context-menu')).not.toBeNull();

      // Wheel zoom
      fireEvent.wheel(svg, { clientX: 800, clientY: 120, deltaY: -200 });
    });

    it('computes dynamic padLeft and prevents G1/G2/G3 label overlap with tick values', () => {
      // Deterministic sizing from readout precision & unit length
      const autoPad = computeMultiGraphPadLeft('auto', 1);
      expect(autoPad).toBe(26 + 10 + Math.ceil(11 * 6.5) + 8); // 116px
      expect(computeMultiGraphPadLeft('auto', 0)).toBe(26 + 10 + Math.ceil(10 * 6.5) + 8); // 109px
      expect(computeMultiGraphPadLeft(4, 1)).toBe(autoPad);
      expect(computeMultiGraphPadLeft(6, 1)).toBe(autoPad);
      // High precision expands beyond autoPad
      expect(computeMultiGraphPadLeft(9, 2)).toBeGreaterThan(autoPad);
      expect(computeMultiGraphPadLeft(9, 4)).toBeLessThanOrEqual(160);

      // Narrow widths (< 220px) shrink padLeft to avoid overflowing the viewBox
      for (const narrowW of [200, 180, 124, 100]) {
        const p = computeMultiGraphPadLeft('auto', 1, narrowW, 24);
        const plotW = Math.max(1, narrowW - p - 24);
        expect(p + plotW + 24).toBeLessThanOrEqual(narrowW);
      }
      expect(computeMultiGraphPadLeft('auto', 1, 100, 24)).toBe(0);

      const wideResults = {
        time: [0, 1e-4, 2e-4],
        rpm: [-150, 400, 1000],
        duty: [-0.5, 3, 7],
        I_load: [-3.8, 2.5, 8.5],
      };
      const wideReg = {
        id: 'osci_overlap',
        name: 'Osci Overlap',
        numGraphs: 3 as const,
        signals: ['rpm', 'duty', 'I_load'],
        signalGraphs: { rpm: 1 as const, duty: 2 as const, I_load: 3 as const },
        hiddenSignals: [],
        yScaleMode: 'auto' as const,
        cursorsEnabled: false,
      };
      for (const digits of ['auto', 9] as const) {
        const { container, unmount } = render(
          <FullScreenMultiGraphChart
            numGraphs={3}
            width={1000}
            height={480}
            time={wideResults.time}
            signals={wideResults}
            activeSignals={wideReg.signals}
            signalGraphs={wideReg.signalGraphs}
            colorOf={() => '#38bdf8'}
            theme="dark"
            hoverIndex={null}
            onHoverIndex={() => {}}
            cursorA={null}
            cursorB={null}
            onSetCursor={() => {}}
            viewStart={0}
            viewEnd={2e-4}
            onZoomAt={() => {}}
            onZoomRange={() => {}}
            onResetZoom={() => {}}
            onPanSeconds={() => {}}
            digits={digits}
          />,
        );

        const subplots = container.querySelectorAll('.multi-graph-subplot');
        expect(subplots.length).toBe(3);

        subplots.forEach((subplot) => {
          const gLabel = subplot.querySelector('.multi-graph-label');
          expect(gLabel).not.toBeNull();
          expect(Number(gLabel!.getAttribute('x'))).toBe(8);

          const ticks = subplot.querySelectorAll('.multi-graph-tick');
          expect(ticks.length).toBeGreaterThanOrEqual(3);
          ticks.forEach((tick) => {
            const tickX = Number(tick.getAttribute('x'));
            const text = tick.textContent ?? '';
            const estimatedLeftEdge = tickX - text.length * 6.5;
            expect(estimatedLeftEdge).toBeGreaterThan(26);
          });
        });
        unmount();
      }
    });

    it('keeps narrow Multi-Graph within viewBox, keeps padLeft stable on zoom/pan, and skips path rebuilds when digits changes', () => {
      const time = [0, 1e-4, 2e-4, 3e-4, 4e-4];
      const signals = {
        V_out: [0, 1000, 500, -0.001, 0.001],
        I_L: [-4, 8, 2, -0.002, 0.002],
      };
      const baseProps = {
        numGraphs: 2 as const,
        height: 360,
        time,
        signals,
        activeSignals: ['V_out', 'I_L'],
        signalGraphs: { V_out: 1, I_L: 2 },
        colorOf: () => '#38bdf8',
        theme: 'dark' as const,
        hoverIndex: null,
        onHoverIndex: () => {},
        cursorA: null,
        cursorB: null,
        onSetCursor: () => {},
        onZoomAt: () => {},
        onZoomRange: () => {},
        onResetZoom: () => {},
        onPanSeconds: () => {},
        rendererMode: 'svg' as const,
      };

      // 1. Narrow viewport (< 220px) never overflows viewBox
      const narrow = render(
        <FullScreenMultiGraphChart {...baseProps} width={180} viewStart={0} viewEnd={4e-4} />,
      );
      const narrowPlot = narrow.container.querySelector('.waveform-plot-area') as SVGRectElement;
      const narrowX = Number(narrowPlot.getAttribute('x'));
      const narrowW = Number(narrowPlot.getAttribute('width'));
      expect(narrowX + narrowW + 24).toBeLessThanOrEqual(180);
      narrow.unmount();

      // 2. padLeft stays strictly identical across zoom/pan windows with vastly different Y ranges
      const stable = render(
        <FullScreenMultiGraphChart {...baseProps} width={1000} viewStart={0} viewEnd={2e-4} digits="auto" />,
      );
      const padBefore = Number(
        (stable.container.querySelector('.waveform-plot-area') as SVGRectElement).getAttribute('x'),
      );
      stable.rerender(
        <FullScreenMultiGraphChart {...baseProps} width={1000} viewStart={3e-4} viewEnd={4e-4} digits="auto" />,
      );
      const padAfter = Number(
        (stable.container.querySelector('.waveform-plot-area') as SVGRectElement).getAttribute('x'),
      );
      expect(padAfter).toBe(padBefore);
      stable.unmount();

      // 3. Changing digits within the same padLeft bucket does not rebuild SVG trace paths
      const spy = vi.spyOn(chartData, 'buildEnvelopeSvgPath');
      try {
        const rendered = render(
          <FullScreenMultiGraphChart {...baseProps} width={1000} viewStart={0} viewEnd={4e-4} digits="auto" />,
        );
        const callsAfterMount = spy.mock.calls.length;
        expect(callsAfterMount).toBeGreaterThan(0);

        rendered.rerender(
          <FullScreenMultiGraphChart {...baseProps} width={1000} viewStart={0} viewEnd={4e-4} digits={4} />,
        );
        expect(spy.mock.calls.length).toBe(callsAfterMount);

        rendered.rerender(
          <FullScreenMultiGraphChart {...baseProps} width={1000} viewStart={0} viewEnd={4e-4} digits={6} />,
        );
        expect(spy.mock.calls.length).toBe(callsAfterMount);
        rendered.unmount();
      } finally {
        spy.mockRestore();
      }
    });

    it('renders Stacked lanes with CTM interactions, cursor drag, pan, and time zoom', () => {
      const { result } = renderHook(() =>
        useScopeController({
          results: dummyResults,
          components: dummyComponents,
          selectedScope: 'SCOPE.1',
        }),
      );

      const { container, rerender } = render(
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={dummyComponents}
          results={dummyResults}
          displayLayout="stacked"
          scope={result.current}
        />,
      );

      const syncStacked = () =>
        rerender(
          <ScopeViewTab
            selectedScope="SCOPE.1"
            components={dummyComponents}
            results={dummyResults}
            displayLayout="stacked"
            scope={result.current}
          />,
        );

      expect(container.querySelectorAll('.stacked-lane').length).toBe(2);

      const svg = container.querySelector('.full-waveform-svg') as SVGSVGElement;
      // Stacked uses padLeft = 68, padRight = 24 -> plotW = 908
      mockSvgGeometry(svg, { scale: 1.5, offsetX: 30 });

      // Hover crosshair
      fireEvent.mouseMove(svg, { clientX: 1.5 * (68 + 0.5 * 908) + 30, clientY: 120 });
      expect(container.querySelector('.hover-crosshair')).not.toBeNull();
      fireEvent.mouseLeave(svg);

      // CTM click places cursor A at exact sample 4
      fireEvent.click(svg, { clientX: 1.5 * (68 + 0.38 * 908) + 30, clientY: 120 });
      expect(result.current.cursorA).toBe(4);
      syncStacked();

      // Drag cursor handle A
      const handleA = container.querySelector('.cursor-handle-a') as Element;
      expect(handleA).not.toBeNull();
      fireEvent.pointerDown(handleA, { clientX: 500, clientY: 10 });
      fireEvent.pointerMove(window, { clientX: 1.5 * (68 + 0.78 * 908) + 30, clientY: 10 });
      fireEvent.pointerUp(window);
      expect(result.current.cursorA).toBe(8);
      syncStacked();

      // Drag zoom
      fireEvent.pointerDown(svg, { button: 0, clientX: 300, clientY: 120 });
      fireEvent.pointerMove(window, { clientX: 900, clientY: 120 });
      expect(container.textContent).toContain('Drag to Zoom');
      fireEvent.pointerUp(window);
      expect(result.current.view).not.toBeNull();
      syncStacked();

      // Middle-click pan
      const beforePan = result.current.view!.start;
      fireEvent.pointerDown(svg, { button: 1, clientX: 600, clientY: 120 });
      fireEvent.pointerMove(window, { clientX: 750, clientY: 120 });
      fireEvent.pointerUp(window);
      expect(result.current.view!.start).not.toBe(beforePan);

      // Wheel zoom & context menu
      fireEvent.wheel(svg, { clientX: 700, clientY: 120, deltaY: 200 });
      fireEvent.contextMenu(svg, { clientX: 700, clientY: 120 });
      expect(screen.getByTestId('scope-context-menu')).not.toBeNull();
    });

    it('toggles signal visibility from Metrics table and forwards results to ScopeChannelManager', () => {
      const compsWithMosfet: EditorComponent[] = [
        ...dummyComponents,
        {
          type: 28,
          name: 'S.1',
          family: 'LK',
          position: [50, 50],
          orientation: 0,
          parameters: {},
          inputLabels: [],
          outputLabels: [],
        },
      ];
      const resultsWithLoss = {
        ...dummyResults,
        Ploss_S1: [],
        'Ploss_S.1': [1, 2, 3, 4, 5, 6, 5, 4, 3, 2, 1],
      };

      render(
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={compsWithMosfet}
          results={resultsWithLoss}
          displayLayout="overlay"
        />,
      );

      // Metrics row click toggles Active -> Hidden
      fireEvent.click(screen.getByTestId('scope-view-tab-metrics'));
      const table = screen.getByTestId('scope-flat-metrics');
      expect(table.textContent).toContain('Active');
      fireEvent.click(within(table).getByText('V_out'));
      expect(table.textContent).toContain('Hidden');

      // Channel Manager receives `results`, so recorded Ploss_S.1 appears while unrecorded Tj_S.1 is hidden
      fireEvent.click(screen.getByTestId('scope-manage-channels-btn'));
      expect(screen.getByText('Ploss_S.1')).not.toBeNull();
      expect(screen.queryByText('Tj_S.1')).toBeNull();
    });

    it('hides duplicate Row 2 layout switcher when right sidebar is open and shows it when collapsed or standalone', () => {
      const reg = {
        id: 'osci_row2',
        name: 'Osci 1',
        numGraphs: 2 as const,
        signals: ['V_out', 'I_L'],
        signalGraphs: { V_out: 1 as const, I_L: 2 as const },
        hiddenSignals: [],
        yScaleMode: 'auto' as const,
        cursorsEnabled: false,
      };
      const onToggleSidebar = vi.fn();

      const { rerender } = render(
        <ScopeViewTab
          selectedScope="Osci 1"
          graphRegister={reg}
          components={dummyComponents}
          results={dummyResults}
          displayLayout="2-graphs"
          isSidebarOpen={true}
          onToggleSidebar={onToggleSidebar}
        />,
      );
      expect(screen.queryByTestId('scope-tab-layout-switcher')).toBeNull();

      rerender(
        <ScopeViewTab
          selectedScope="Osci 1"
          graphRegister={reg}
          components={dummyComponents}
          results={dummyResults}
          displayLayout="2-graphs"
          isSidebarOpen={false}
          onToggleSidebar={onToggleSidebar}
        />,
      );
      expect(screen.getByTestId('scope-tab-layout-switcher')).not.toBeNull();
    });

    it('keeps waveform tooltip above Canvas2D and SVG layers and renders values on MultiGraphChart hover', async () => {
      // @ts-expect-error node fs dynamic import in Vitest environment
      const fs = await import(/* @vite-ignore */ 'node:fs');
      // @ts-expect-error node path dynamic import in Vitest environment
      const path = await import(/* @vite-ignore */ 'node:path');

      const cwd = (globalThis as unknown as { process?: { cwd: () => string } }).process?.cwd() ?? '.';
      const propertiesCss: string = fs.readFileSync(path.resolve(cwd, 'src/styles/properties.css'), 'utf8');
      const scopeCss: string = fs.readFileSync(path.resolve(cwd, 'src/styles/scope.css'), 'utf8');

      const tooltipBlock = propertiesCss.match(/^\.waveform-tooltip\s*\{([^}]*)\}/m)?.[1] ?? '';
      const svgBlock = scopeCss.match(/^\.full-waveform-svg\s*\{([^}]*)\}/m)?.[1] ?? '';
      const wrapBlock = scopeCss.match(/^\.full-waveform-wrap\s*\{([^}]*)\}/m)?.[1] ?? '';

      const tooltipZ = Number(tooltipBlock.match(/z-index:\s*(\d+)/)?.[1]);
      const svgZ = Number(svgBlock.match(/z-index:\s*(\d+)/)?.[1]);
      expect(Number.isFinite(tooltipZ)).toBe(true);
      expect(Number.isFinite(svgZ)).toBe(true);
      expect(tooltipZ).toBeGreaterThan(svgZ);
      expect(tooltipZ).toBeGreaterThan(1);
      expect(wrapBlock).toMatch(/isolation:\s*isolate/);

      let hoverIndex: number | null = null;
      const onHoverIndex = vi.fn((idx: number | null) => {
        hoverIndex = idx;
      });
      const colorOf = (name: string) => (name === 'V_out' ? '#38bdf8' : '#22c55e');

      const { container, rerender } = render(
        <FullScreenMultiGraphChart
          numGraphs={2}
          width={1000}
          height={480}
          time={dummyResults.time}
          signals={dummyResults}
          activeSignals={['V_out', 'I_L']}
          signalGraphs={{ V_out: 1, I_L: 2 }}
          colorOf={colorOf}
          theme="dark"
          hoverIndex={hoverIndex}
          onHoverIndex={onHoverIndex}
          cursorA={null}
          cursorB={null}
          onSetCursor={vi.fn()}
          viewStart={0}
          viewEnd={1e-3}
          onZoomAt={vi.fn()}
          onZoomRange={vi.fn()}
          onResetZoom={vi.fn()}
          onPanSeconds={vi.fn()}
        />,
      );

      const svg = container.querySelector('.full-waveform-svg') as SVGSVGElement;
      expect(svg).not.toBeNull();
      vi.spyOn(svg, 'getBoundingClientRect').mockReturnValue({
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

      fireEvent.mouseMove(svg, { clientX: 500, clientY: 200 });
      expect(onHoverIndex).toHaveBeenCalled();
      expect(hoverIndex).not.toBeNull();

      rerender(
        <FullScreenMultiGraphChart
          numGraphs={2}
          width={1000}
          height={480}
          time={dummyResults.time}
          signals={dummyResults}
          activeSignals={['V_out', 'I_L']}
          signalGraphs={{ V_out: 1, I_L: 2 }}
          colorOf={colorOf}
          theme="dark"
          hoverIndex={hoverIndex}
          onHoverIndex={onHoverIndex}
          cursorA={null}
          cursorB={null}
          onSetCursor={vi.fn()}
          viewStart={0}
          viewEnd={1e-3}
          onZoomAt={vi.fn()}
          onZoomRange={vi.fn()}
          onResetZoom={vi.fn()}
          onPanSeconds={vi.fn()}
        />,
      );

      const tooltip = container.querySelector('.waveform-tooltip');
      expect(tooltip).not.toBeNull();
      expect(tooltip?.textContent).toContain('t =');
      expect(tooltip?.textContent).toContain('V_out:');
      expect(tooltip?.textContent).toContain('I_L:');
    });

    it('keeps hover tooltip synced when dragging Cursor A handle', () => {
      const { result } = renderHook(() =>
        useScopeController({
          results: dummyResults,
          components: dummyComponents,
          selectedScope: 'SCOPE.1',
        }),
      );

      const { container, rerender } = render(
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
          scope={result.current}
        />,
      );

      fireEvent.click(screen.getByRole('button', { name: /Cursors/i }));
      rerender(
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
          scope={result.current}
        />,
      );

      const svg = container.querySelector('.full-waveform-svg') as SVGSVGElement;
      expect(svg).not.toBeNull();
      vi.spyOn(svg, 'getBoundingClientRect').mockReturnValue({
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

      const handleA = container.querySelector('.cursor-handle-a') as Element;
      expect(handleA).not.toBeNull();
      // Pointer down on handle syncs tooltip immediately even without prior mouseMove on SVG
      fireEvent.pointerDown(handleA, { clientX: 250, clientY: 5 });
      expect(container.querySelector('.waveform-tooltip')).not.toBeNull();

      // Drag cursor above top edge of SVG (clientY = -20) and confirm tooltip stays live
      fireEvent.pointerMove(window, { clientX: 522, clientY: -20 });
      const tooltip = container.querySelector('.waveform-tooltip');
      expect(tooltip).not.toBeNull();
      expect(tooltip?.textContent).toContain('V_out:');
      expect(tooltip?.textContent).toContain('500');
      fireEvent.pointerUp(window);
    });

    it('switches WaveformTooltip to multi-col layout when more than 10 signals are active', () => {
      const names = Array.from({ length: 12 }, (_, i) => `sig_${i}`);
      const sigs: Record<string, number[]> = {};
      for (const n of names) sigs[n] = [1, 2, 3];

      const { container } = render(
        <WaveformTooltip
          time={[0, 1e-3, 2e-3]}
          hoverIndex={1}
          activeSignals={names}
          signals={sigs}
          colorOf={() => '#38bdf8'}
        />,
      );

      expect(container.querySelector('.tooltip-signal-list.multi-col')).not.toBeNull();
    });

    it('shows cursor A/B tile in quick-measure bar only when cursors are enabled', () => {
      const { result } = renderHook(() =>
        useScopeController({
          results: dummyResults,
          components: dummyComponents,
          selectedScope: 'SCOPE.1',
        }),
      );

      const { rerender } = render(
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
          scope={result.current}
        />,
      );

      expect(screen.queryByTestId('dso-quick-cursor-tile')).toBeNull();

      fireEvent.click(screen.getByRole('button', { name: /Cursors/i }));
      rerender(
        <ScopeViewTab
          selectedScope="SCOPE.1"
          components={dummyComponents}
          results={dummyResults}
          displayLayout="overlay"
          scope={result.current}
        />,
      );

      const tile = screen.getByTestId('dso-quick-cursor-tile');
      expect(tile.textContent).toContain('A:');
      expect(tile.textContent).toContain('B:');
      expect(tile.textContent).toContain('Δt:');
      expect(tile.textContent).toContain('1/Δt:');
    });

    it('uses inferSignalUnit in ScopePropertiesPanel cursor table so non-electrical signals omit bogus V units', () => {
      const customResults = {
        time: [0, 1e-4, 2e-4, 3e-4],
        ctrl_state: [0, 1, 2, 3],
        V_out: [0, 10, 20, 30],
      };
      const customReg = {
        id: 'osci_units',
        name: 'Osci Units',
        numGraphs: 1 as const,
        signals: ['ctrl_state', 'V_out'],
        signalGraphs: { ctrl_state: 1 as const, V_out: 1 as const },
        hiddenSignals: [],
        yScaleMode: 'auto' as const,
        cursorsEnabled: true,
      };
      const { result } = renderHook(() =>
        useScopeController({
          results: customResults,
          components: dummyComponents,
          selectedScope: 'Osci Units',
          graphRegister: customReg,
        }),
      );

      const { container } = render(
        <ScopePropertiesPanel
          graphRegister={customReg}
          allComponents={dummyComponents}
          results={customResults}
          displayLayout="overlay"
          onDisplayLayoutChange={vi.fn()}
          scope={result.current}
        />,
      );

      const rows = Array.from(container.querySelectorAll('.sim-cursor-table tbody tr'));
      const ctrlRow = rows.find((r) => r.textContent?.includes('ctrl_state'));
      const vRow = rows.find((r) => r.textContent?.includes('V_out'));
      expect(ctrlRow).toBeDefined();
      expect(vRow).toBeDefined();
      expect(ctrlRow?.textContent).not.toMatch(/\d\s*V/);
      expect(vRow?.textContent).toMatch(/V/);
    });

    it('exposes Export PNG in toolbar and context menu and fails gracefully when no canvas is available', () => {
      const origCreateObjUrl = window.URL.createObjectURL;
      const origRevokeObjUrl = window.URL.revokeObjectURL;
      window.URL.createObjectURL = vi.fn(() => 'blob:mock-png');
      window.URL.revokeObjectURL = vi.fn();

      try {
        const { container } = render(
          <ScopeViewTab
            selectedScope="SCOPE.1"
            components={dummyComponents}
            results={dummyResults}
            displayLayout="overlay"
            filename="buck converter"
          />,
        );

        // No <canvas> exists in jsdom SVG fallback
        expect(container.querySelector('.dso-chart-container canvas')).toBeNull();

        // Toolbar button exists and clicking it does not throw or trigger download
        const toolbarBtn = screen.getByTestId('scope-export-png-btn');
        expect(toolbarBtn).toBeDefined();
        expect(toolbarBtn.textContent).toContain('Export PNG');
        expect(() => fireEvent.click(toolbarBtn)).not.toThrow();
        expect(window.URL.createObjectURL).not.toHaveBeenCalled();

        // Context menu item exists and clicking it does not throw or trigger download
        const svg = container.querySelector('.full-waveform-svg') as SVGSVGElement;
        fireEvent.contextMenu(svg, { clientX: 200, clientY: 200 });
        const menu = screen.getByTestId('scope-context-menu');
        const menuItem = within(menu).getByRole('button', { name: /Export PNG/i });
        expect(menuItem).toBeDefined();
        expect(() => fireEvent.click(menuItem)).not.toThrow();
        expect(window.URL.createObjectURL).not.toHaveBeenCalled();
        expect(screen.queryByTestId('scope-context-menu')).toBeNull();
      } finally {
        window.URL.createObjectURL = origCreateObjUrl;
        window.URL.revokeObjectURL = origRevokeObjUrl;
      }
    });

    it('composites chart canvas and SVG layers with computed CSS token background and downloads a PNG', async () => {
      const origCreateObjUrl = window.URL.createObjectURL;
      const origRevokeObjUrl = window.URL.revokeObjectURL;
      const origCreateElement = document.createElement.bind(document);
      const origGetComputedStyle = window.getComputedStyle.bind(window);
      const origAnchorClick = HTMLAnchorElement.prototype.click;
      const origImage = window.Image;

      const fillRect = vi.fn();
      const drawImage = vi.fn();
      const mockCtx = {
        fillStyle: '',
        fillRect,
        drawImage,
      };
      const toBlob = vi.fn((cb: BlobCallback, type?: string) => {
        expect(type).toBe('image/png');
        cb(new Blob(['png'], { type: 'image/png' }));
      });
      const clickedDownloads: string[] = [];
      let loadedSvgImages = 0;

      class MockImage {
        onload: (() => void) | null = null;
        onerror: ((err: unknown) => void) | null = null;
        set src(_value: string) {
          loadedSvgImages++;
          queueMicrotask(() => this.onload?.());
        }
      }

      window.Image = MockImage as unknown as typeof Image;
      window.URL.createObjectURL = vi.fn(() => 'blob:mock-asset');
      window.URL.revokeObjectURL = vi.fn();
      HTMLAnchorElement.prototype.click = function mockClick(this: HTMLAnchorElement) {
        clickedDownloads.push(this.download);
      };
      vi.spyOn(window, 'getComputedStyle').mockImplementation((el: Element) => {
        const real = origGetComputedStyle(el);
        if (el === document.documentElement) {
          return {
            ...real,
            getPropertyValue: (prop: string) => (prop === '--chart-plot-bg' ? 'rgb(11, 17, 32)' : ''),
          } as CSSStyleDeclaration;
        }
        return real;
      });
      vi.spyOn(document, 'createElement').mockImplementation((tagName: string, options?: ElementCreationOptions) => {
        const el = origCreateElement(tagName, options);
        if (tagName.toLowerCase() === 'canvas') {
          (el as HTMLCanvasElement).getContext = (() => mockCtx) as unknown as HTMLCanvasElement['getContext'];
          (el as HTMLCanvasElement).toBlob = toBlob;
        }
        return el;
      });

      try {
        const { container } = render(
          <ScopeViewTab
            selectedScope="SCOPE.1"
            components={dummyComponents}
            results={dummyResults}
            displayLayout="overlay"
            filename="buck converter"
          />,
        );

        const chartContainer = container.querySelector('.dso-chart-container') as HTMLDivElement;
        const chartCanvas = origCreateElement('canvas');
        chartCanvas.width = 800;
        chartCanvas.height = 400;
        chartContainer.insertBefore(chartCanvas, chartContainer.firstChild);

        fireEvent.click(screen.getByTestId('scope-export-png-btn'));

        await waitFor(() => {
          expect(clickedDownloads).toEqual(['buck_converter.png']);
        });
        expect(mockCtx.fillStyle).toBe('rgb(11, 17, 32)');
        expect(fillRect).toHaveBeenCalledWith(0, 0, 1000, 480);
        // Canvas trace layer + SVG axes/labels layer both drawn
        expect(drawImage).toHaveBeenCalledWith(chartCanvas, 0, 0, 1000, 480);
        expect(loadedSvgImages).toBeGreaterThanOrEqual(1);
        expect(drawImage.mock.calls.length).toBeGreaterThanOrEqual(2);
        expect(toBlob).toHaveBeenCalledTimes(1);
      } finally {
        vi.restoreAllMocks();
        window.Image = origImage;
        window.URL.createObjectURL = origCreateObjUrl;
        window.URL.revokeObjectURL = origRevokeObjUrl;
        HTMLAnchorElement.prototype.click = origAnchorClick;
      }
    });

    it('exports SVG-only chart (forced-SVG mode) to PNG when no canvas is present', async () => {
      const origCreateObjUrl = window.URL.createObjectURL;
      const origRevokeObjUrl = window.URL.revokeObjectURL;
      const origCreateElement = document.createElement.bind(document);
      const origAnchorClick = HTMLAnchorElement.prototype.click;
      const origImage = window.Image;

      const drawImage = vi.fn();
      const mockCtx = {
        fillStyle: '',
        fillRect: vi.fn(),
        drawImage,
      };
      const toBlob = vi.fn((cb: BlobCallback) => {
        cb(new Blob(['png'], { type: 'image/png' }));
      });
      const clickedDownloads: string[] = [];

      class MockImage {
        onload: (() => void) | null = null;
        onerror: ((err: unknown) => void) | null = null;
        set src(_value: string) {
          queueMicrotask(() => this.onload?.());
        }
      }

      window.Image = MockImage as unknown as typeof Image;
      window.URL.createObjectURL = vi.fn(() => 'blob:mock-svg-png');
      window.URL.revokeObjectURL = vi.fn();
      HTMLAnchorElement.prototype.click = function mockClick(this: HTMLAnchorElement) {
        clickedDownloads.push(this.download);
      };
      vi.spyOn(document, 'createElement').mockImplementation((tagName: string, options?: ElementCreationOptions) => {
        const el = origCreateElement(tagName, options);
        if (tagName.toLowerCase() === 'canvas') {
          (el as HTMLCanvasElement).getContext = (() => mockCtx) as unknown as HTMLCanvasElement['getContext'];
          (el as HTMLCanvasElement).toBlob = toBlob;
        }
        return el;
      });

      try {
        const { container } = render(
          <ScopeViewTab
            selectedScope="SCOPE.1"
            components={dummyComponents}
            results={dummyResults}
            displayLayout="overlay"
            filename="svg mode"
          />,
        );

        expect(container.querySelector('.dso-chart-container canvas')).toBeNull();
        expect(container.querySelector('.dso-chart-container svg.full-waveform-svg')).not.toBeNull();

        fireEvent.click(screen.getByTestId('scope-export-png-btn'));

        await waitFor(() => {
          expect(clickedDownloads).toEqual(['svg_mode.png']);
        });
        expect(drawImage).toHaveBeenCalledTimes(1);
        expect(toBlob).toHaveBeenCalledTimes(1);
      } finally {
        vi.restoreAllMocks();
        window.Image = origImage;
        window.URL.createObjectURL = origCreateObjUrl;
        window.URL.revokeObjectURL = origRevokeObjUrl;
        HTMLAnchorElement.prototype.click = origAnchorClick;
      }
    });
  });
});


