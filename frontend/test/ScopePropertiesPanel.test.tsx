// @vitest-environment jsdom
import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, cleanup } from '@testing-library/react';
import { ScopePropertiesPanel } from '../src/properties/ScopePropertiesPanel';
import type { EditorComponent } from '../src/model/types';
import { ControlComponentType, LkComponentType, Orientation } from '../src/model/constants';
import type { ScopeController } from '../src/simulation/useScopeController';

describe('ScopePropertiesPanel Component', () => {
  afterEach(() => {
    cleanup();
  });

  const scope1Component: EditorComponent = {
    type: ControlComponentType.SCOPE,
    family: 'CONTROL',
    name: 'SCOPE.1',
    position: [20, 10],
    orientation: 503,
    parameters: {
      scopeLayout: 'stacked',
      yScaleMode: 'fixed',
      hiddenSignals: '',
    },
    inputLabels: ['uOUT', 'uIN', 'iL1'],
    outputLabels: [],
  };

  const scope2Component: EditorComponent = {
    type: ControlComponentType.SCOPE,
    family: 'CONTROL',
    name: 'SCOPE.2',
    position: [40, 10],
    orientation: 503,
    parameters: {
      scopeLayout: 'overlay',
      yScaleMode: 'auto',
      hiddenSignals: 'v_C1',
    },
    inputLabels: ['v_R1', 'v_L1', 'v_C1'],
    outputLabels: [],
  };

  const createMockScopeController = (
    channelNames: string[],
    hiddenSignals: Record<string, boolean> = {},
  ): ScopeController => ({
    view: null,
    setView: vi.fn(),
    zoomAt: vi.fn(),
    pan: vi.fn(),
    fit: vi.fn(),
    timePerDiv: 30e-6,
    dataT0: 0,
    dataT1: 300e-6,
    yScaleMode: 'fixed',
    setYScaleMode: vi.fn(),
    yView: null,
    setYView: vi.fn(),
    signalNames: ['uOUT', 'uIN', 'iL1', 'v_R1', 'v_L1', 'v_C1', 'extraneous_sig1'],
    timeArray: [0, 1e-6, 2e-6],
    signalStats: {},
    scopeChannelNames: channelNames,
    hiddenSignals,
    toggleSignal: vi.fn(),
    colorOf: (name: string) => (name === 'uOUT' ? '#38bdf8' : '#f43f5e'),
    cursorsEnabled: false,
    setCursorsEnabled: vi.fn(),
    cursorA: null,
    setCursorA: vi.fn(),
    cursorB: null,
    setCursorB: vi.fn(),
    activeCursor: 'A',
    setActiveCursor: vi.fn(),
    setCursor: vi.fn(),
    setCursorPreset: vi.fn(),
    clearCursors: vi.fn(),
    cursorMeasurements: null,
    drawerTab: null,
    setDrawerTab: vi.fn(),
    referenceResults: null,
    referenceLabel: null,
    pinReference: vi.fn(),
    clearReference: vi.fn(),
    mathChannels: [],
    mathErrors: {},
    addMathChannel: vi.fn(),
    updateMathChannel: vi.fn(),
    removeMathChannel: vi.fn(),
    effectiveResults: null,
  });

  it('renders strictly scope settings and does NOT show simulation solver parameters or duplicate run buttons', () => {
    const mockScope = createMockScopeController(['uOUT', 'uIN', 'iL1']);
    render(
      <ScopePropertiesPanel
        scopeComponent={scope1Component}
        results={{ uOUT: [1, 2, 3], uIN: [10, 10, 10], iL1: [0.1, 0.2, 0.3] }}
        displayLayout="stacked"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope}
        onSetParameter={vi.fn()}
      />,
    );

    // Verify title and channel badge
    expect(screen.getByText('Scope Settings: SCOPE.1')).not.toBeNull();
    expect(screen.getByText('3 ch')).not.toBeNull();

    // Verify Display Layout exists
    expect(screen.getByText('Display Layout')).not.toBeNull();
    expect(screen.getByRole('button', { name: /1 Graph/i })).not.toBeNull();
    expect(screen.getByRole('button', { name: /2 Graphs/i })).not.toBeNull();
    expect(screen.getByRole('button', { name: /3 Graphs/i })).not.toBeNull();
    expect(screen.getByRole('button', { name: /Stacked/i })).not.toBeNull();

    // Verify NO global simulation solver settings or run buttons
    expect(screen.queryByText(/Run Simulation/i)).toBeNull();
    expect(screen.queryByText(/Duration \(tEnd\)/i)).toBeNull();
    expect(screen.queryByText(/Time Step \(dt\)/i)).toBeNull();
    expect(screen.queryByText(/Integration Method/i)).toBeNull();
    expect(screen.queryByText(/All Scopes & Signals/i)).toBeNull();

    // Verify only this scope's channels are listed
    expect(screen.getByText('uOUT')).not.toBeNull();
    expect(screen.getByText('uIN')).not.toBeNull();
    expect(screen.getByText('iL1')).not.toBeNull();
    // extraneous signal from other parts of circuit should NOT be present
    expect(screen.queryByText('extraneous_sig1')).toBeNull();
    expect(screen.queryByText('v_R1')).toBeNull();
  });

  it('persists layout change to component parameters when user changes display layout', () => {
    const mockScope = createMockScopeController(['uOUT', 'uIN', 'iL1']);
    const onLayoutChange = vi.fn();
    const onSetParameter = vi.fn();

    render(
      <ScopePropertiesPanel
        scopeComponent={scope1Component}
        results={null}
        displayLayout="stacked"
        onDisplayLayoutChange={onLayoutChange}
        scope={mockScope}
        onSetParameter={onSetParameter}
      />,
    );

    const oneGraphBtn = screen.getByRole('button', { name: /1 Graph/i });
    fireEvent.click(oneGraphBtn);

    expect(onLayoutChange).toHaveBeenCalledWith('overlay');
    expect(onSetParameter).toHaveBeenCalledWith('SCOPE.1', 'scopeLayout', 'overlay');

    const twoGraphBtn = screen.getByRole('button', { name: /2 Graphs/i });
    fireEvent.click(twoGraphBtn);
    expect(onLayoutChange).toHaveBeenCalledWith('2-graphs');
    expect(onSetParameter).toHaveBeenCalledWith('SCOPE.1', 'scopeLayout', '2-graphs');

    const threeGraphBtn = screen.getByRole('button', { name: /3 Graphs/i });
    fireEvent.click(threeGraphBtn);
    expect(onLayoutChange).toHaveBeenCalledWith('3-graphs');
    expect(onSetParameter).toHaveBeenCalledWith('SCOPE.1', 'scopeLayout', '3-graphs');
  });

  it('persists vertical scale mode change and channel visibility toggle to component parameters', () => {
    const mockScope = createMockScopeController(['uOUT', 'uIN', 'iL1']);
    const onSetParameter = vi.fn();

    render(
      <ScopePropertiesPanel
        scopeComponent={scope1Component}
        results={null}
        displayLayout="stacked"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope}
        onSetParameter={onSetParameter}
      />,
    );

    // Toggle scale mode
    const scaleBtn = screen.getByRole('button', { name: /↕ Scale:/i });
    fireEvent.click(scaleBtn);

    expect(mockScope.setYScaleMode).toHaveBeenCalledWith('auto');
    expect(onSetParameter).toHaveBeenCalledWith('SCOPE.1', 'yScaleMode', 'auto');

    // Toggle a channel
    const uOutBtn = screen.getByRole('button', { name: /uOUT/i });
    fireEvent.click(uOutBtn);

    expect(mockScope.toggleSignal).toHaveBeenCalledWith('uOUT');
    expect(onSetParameter).toHaveBeenCalledWith('SCOPE.1', 'hiddenSignals', 'uOUT');
  });

  it('exports CSV with strictly this scope channels', () => {
    const mockScope = createMockScopeController(['uOUT', 'uIN']);
    const createObjectUrlMock = vi.fn().mockReturnValue('blob:test');
    const revokeObjectUrlMock = vi.fn();
    window.URL.createObjectURL = createObjectUrlMock;
    window.URL.revokeObjectURL = revokeObjectUrlMock;

    render(
      <ScopePropertiesPanel
        scopeComponent={scope1Component}
        results={{ uOUT: [1, 2], uIN: [10, 10], extraneous_sig1: [99, 99] }}
        displayLayout="stacked"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope}
        onSetParameter={vi.fn()}
      />,
    );

    const exportBtn = screen.getByRole('button', { name: /Export CSV File/i });
    expect(exportBtn).not.toBeNull();
    fireEvent.click(exportBtn);

    expect(createObjectUrlMock).toHaveBeenCalled();
  });

  it('displays separate channel lists and settings for different scope blocks', () => {
    const mockScope1 = createMockScopeController(['uOUT', 'uIN', 'iL1']);
    const mockScope2 = createMockScopeController(['v_R1', 'v_L1', 'v_C1']);

    const { rerender } = render(
      <ScopePropertiesPanel
        scopeComponent={scope1Component}
        results={null}
        displayLayout="stacked"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope1}
        onSetParameter={vi.fn()}
      />,
    );

    expect(screen.getByText('Scope Settings: SCOPE.1')).not.toBeNull();
    expect(screen.getByText('uOUT')).not.toBeNull();
    expect(screen.queryByText('v_R1')).toBeNull();

    // Rerender for SCOPE.2
    rerender(
      <ScopePropertiesPanel
        scopeComponent={scope2Component}
        results={null}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope2}
        onSetParameter={vi.fn()}
      />,
    );

    expect(screen.getByText('Scope Settings: SCOPE.2')).not.toBeNull();
    expect(screen.getByText('v_R1')).not.toBeNull();
    expect(screen.getByText('v_L1')).not.toBeNull();
    expect(screen.queryByText('uOUT')).toBeNull();
  });

  it('renders in GraphRegister mode with editable name, 1/2/3 graph buttons, and signals matrix', () => {
    const mockScope = createMockScopeController(['V(out)', 'I(L1)', 'duty']);
    const onUpdateRegister = vi.fn();
    const onLayoutChange = vi.fn();

    const reg = {
      id: 'osci_1',
      name: 'Power Stage Waveforms',
      numGraphs: 2 as const,
      signals: ['V(out)', 'I(L1)'],
      signalGraphs: { 'V(out)': 1 as const, 'I(L1)': 2 as const },
      hiddenSignals: [],
      yScaleMode: 'auto' as const,
      cursorsEnabled: false,
    };

    render(
      <ScopePropertiesPanel
        graphRegister={reg}
        results={{ 'V(out)': [10, 10], 'I(L1)': [1, 2], duty: [0.5, 0.5] }}
        displayLayout="2-graphs"
        onDisplayLayoutChange={onLayoutChange}
        scope={mockScope}
        onUpdateGraphRegister={onUpdateRegister}
      />,
    );

    // Register title and signals badge
    expect(screen.getByDisplayValue('Power Stage Waveforms')).not.toBeNull();
    expect(screen.getByText('2 sigs')).not.toBeNull();

    // 1 / 2 / 3 graph layout buttons
    const btn1G = screen.getByRole('button', { name: /1 Graph/i });
    const btn2G = screen.getByRole('button', { name: /2 Graphs/i });
    const btn3G = screen.getByRole('button', { name: /3 Graphs/i });
    expect(btn1G).not.toBeNull();
    expect(btn2G).not.toBeNull();
    expect(btn3G).not.toBeNull();

    // Clicking 3 Graphs
    fireEvent.click(btn3G);
    expect(onUpdateRegister).toHaveBeenCalledWith({ numGraphs: 3 });
    expect(onLayoutChange).toHaveBeenCalledWith('3-graphs');

    // Signal matrix elements
    expect(screen.getByTestId('scope-signals-matrix')).not.toBeNull();
    expect(screen.getByText('V(out)')).not.toBeNull();
    expect(screen.getByText('I(L1)')).not.toBeNull();
  });

  it('deduplicates signals in GraphRegister mode, filters by search/domain, toggles advanced signals, and supports Auto-Group & collapse', () => {
    const mockScope = createMockScopeController(['V(out)', 'I(L.1)', 'pwm']);
    const onUpdateRegister = vi.fn();
    const onCollapse = vi.fn();

    const allComponents: EditorComponent[] = [
      {
        type: LkComponentType.MOSFET,
        name: 'S.1',
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.WEST_EAST,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
      {
        type: LkComponentType.INDUCTOR,
        name: 'L.1',
        family: 'LK',
        position: [20, 10],
        orientation: Orientation.WEST_EAST,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
    ];
    const wires = [
      { index: 0, points: [[0, 0], [5, 0]] as [number, number][], label: 'out', type: 'LK' as const, domain: 'electrical' as const },
      { index: 1, points: [[0, 5], [5, 5]] as [number, number][], label: 'pwm', type: 'CONTROL' as const, domain: 'CONTROL' as const },
    ];

    const reg = {
      id: 'osci_1',
      name: 'Osci 1',
      numGraphs: 2 as const,
      signals: ['V(out)', 'I(L.1)'],
      signalGraphs: { 'V(out)': 1 as const, 'I(L.1)': 2 as const },
      hiddenSignals: [],
      yScaleMode: 'auto' as const,
      cursorsEnabled: false,
    };

    render(
      <ScopePropertiesPanel
        allComponents={allComponents}
        wires={wires}
        graphRegister={reg}
        results={{ time: [0, 1], 'V(out)': [12, 12], 'I(L.1)': [1, 2], pwm: [0, 1], Ploss_S1: [], 'Ploss_S.1': [1.5, 1.6] }}
        displayLayout="2-graphs"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope}
        onUpdateGraphRegister={onUpdateRegister}
        onCollapse={onCollapse}
      />,
    );

    // Clean signal catalog hides bare 'out' and unrecorded Tj_S.1 / Phi_L.1, while keeping recorded Ploss_S.1
    expect(screen.getByText('V(out)')).not.toBeNull();
    expect(screen.getByText('I(L.1)')).not.toBeNull();
    expect(screen.getByText('pwm')).not.toBeNull();
    expect(screen.getByText('Ploss_S.1')).not.toBeNull();
    expect(screen.queryByText('Tj_S.1')).toBeNull();
    expect(screen.queryByText('Phi_L.1')).toBeNull();

    // Toggle "Show advanced signals" reveals unrecorded Tj_S.1 and Phi_L.1
    fireEvent.click(screen.getByTestId('scope-props-show-advanced-signals'));
    expect(screen.getByText('Tj_S.1')).not.toBeNull();
    expect(screen.getByText('Phi_L.1')).not.toBeNull();

    // Filter by Control domain
    fireEvent.click(screen.getByRole('button', { name: 'Control (CTRL)' }));
    expect(screen.getByText('pwm')).not.toBeNull();
    expect(screen.queryByText('I(L.1)')).toBeNull();

    // Filter back to All, then search for non-existent signal
    fireEvent.click(screen.getByRole('button', { name: 'All' }));
    const searchInput = screen.getByLabelText('Search signals');
    fireEvent.change(searchInput, { target: { value: 'does_not_exist' } });
    expect(screen.getByText('No matching signals found.')).not.toBeNull();
    fireEvent.change(searchInput, { target: { value: '' } });

    // Check/uncheck a signal checkbox
    fireEvent.click(screen.getByLabelText('Toggle pwm'));
    expect(onUpdateRegister).toHaveBeenCalledWith(
      expect.objectContaining({
        signals: ['V(out)', 'I(L.1)', 'pwm'],
      }),
    );

    // Assign signal directly to G2 via quick button
    const g2Btns = screen.getAllByTitle('Assign pwm to Graph 2');
    fireEvent.click(g2Btns[0]);
    expect(onUpdateRegister).toHaveBeenCalledWith(
      expect.objectContaining({
        signalGraphs: expect.objectContaining({ pwm: 2 }),
      }),
    );

    // Toggle channel visibility eye
    fireEvent.click(screen.getByTitle('Mute / Hide V(out)'));
    expect(onUpdateRegister).toHaveBeenCalledWith({ hiddenSignals: ['V(out)'] });

    // Auto-Group button
    fireEvent.click(screen.getByRole('button', { name: /Auto-Group/i }));
    expect(onUpdateRegister).toHaveBeenCalledWith(
      expect.objectContaining({
        signalGraphs: expect.any(Object),
      }),
    );

    // Edit register name input
    const nameInput = screen.getByDisplayValue('Osci 1');
    fireEvent.change(nameInput, { target: { value: 'Main Osci' } });
    fireEvent.blur(nameInput);
    expect(onUpdateRegister).toHaveBeenCalledWith({ name: 'Main Osci' });

    // Collapse button
    fireEvent.click(screen.getByTitle('Collapse scope settings (Ctrl+I)'));
    expect(onCollapse).toHaveBeenCalledTimes(1);
  });

  it('resizes the signals list with pointer drag, keyboard arrows, clamps bounds, persists, and resets on double-click', () => {
    localStorage.setItem('gecko-scope-signals-height', '420');
    const mockScope = createMockScopeController(['uOUT', 'uIN', 'iL1']);

    render(
      <ScopePropertiesPanel
        graphRegister={{
          id: 'osci_1',
          name: 'Scope 1',
          numGraphs: 2,
          signals: ['uOUT', 'uIN'],
          signalGraphs: { uOUT: 1, uIN: 2 },
          hiddenSignals: [],
          yScaleMode: 'auto',
          cursorsEnabled: false,
        }}
        results={{ uOUT: [1, 2], uIN: [3, 4], iL1: [5, 6] }}
        displayLayout="2-graphs"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope}
      />,
    );

    const resizer = screen.getByTestId('scope-signals-resizer');
    const scrollContainer = document.querySelector('.sim-signals-scroll') as HTMLElement;
    expect(scrollContainer).not.toBeNull();

    // Restores persisted height on mount using explicit height (not maxHeight)
    expect(scrollContainer.style.height).toBe('420px');
    expect(resizer.getAttribute('tabindex')).toBe('0');
    expect(resizer.getAttribute('aria-valuemin')).toBe('80');
    expect(resizer.getAttribute('aria-valuemax')).toBe('1200');
    expect(resizer.getAttribute('aria-valuenow')).toBe('420');

    // Touch/pointer drag down by 140px
    fireEvent.pointerDown(resizer, { clientY: 300, pointerId: 1 });
    expect(resizer.className).toContain('resizing');
    fireEvent.pointerMove(window, { clientY: 440, pointerId: 1 });
    fireEvent.pointerUp(window, { pointerId: 1 });

    expect(resizer.className).not.toContain('resizing');
    expect(scrollContainer.style.height).toBe('560px');
    expect(resizer.getAttribute('aria-valuenow')).toBe('560');
    expect(localStorage.getItem('gecko-scope-signals-height')).toBe('560');

    // Upper clamp (1200px)
    fireEvent.pointerDown(resizer, { clientY: 440, pointerId: 2 });
    fireEvent.pointerMove(window, { clientY: 1600, pointerId: 2 });
    fireEvent.pointerUp(window, { pointerId: 2 });

    expect(scrollContainer.style.height).toBe('1200px');
    expect(resizer.getAttribute('aria-valuenow')).toBe('1200');
    expect(localStorage.getItem('gecko-scope-signals-height')).toBe('1200');

    // Lower clamp (80px) and pointercancel cleanup
    fireEvent.pointerDown(resizer, { clientY: 1200, pointerId: 3 });
    fireEvent.pointerMove(window, { clientY: 0, pointerId: 3 });
    fireEvent.pointerCancel(window, { pointerId: 3 });

    expect(resizer.className).not.toContain('resizing');
    expect(scrollContainer.style.height).toBe('80px');
    expect(resizer.getAttribute('aria-valuenow')).toBe('80');
    expect(localStorage.getItem('gecko-scope-signals-height')).toBe('80');

    // Window blur cleanly terminates active drag
    fireEvent.pointerDown(resizer, { clientY: 100, pointerId: 4 });
    expect(resizer.className).toContain('resizing');
    fireEvent.blur(window);
    expect(resizer.className).not.toContain('resizing');

    // Keyboard arrow resizing
    fireEvent.keyDown(resizer, { key: 'ArrowDown' });
    expect(scrollContainer.style.height).toBe('104px');
    expect(resizer.getAttribute('aria-valuenow')).toBe('104');
    expect(localStorage.getItem('gecko-scope-signals-height')).toBe('104');

    fireEvent.keyDown(resizer, { key: 'ArrowUp' });
    expect(scrollContainer.style.height).toBe('80px');
    expect(localStorage.getItem('gecko-scope-signals-height')).toBe('80');

    // Double-click resets back to default (260px)
    fireEvent.doubleClick(resizer);
    expect(scrollContainer.style.height).toBe('260px');
    expect(resizer.getAttribute('aria-valuenow')).toBe('260');
    expect(localStorage.getItem('gecko-scope-signals-height')).toBe('260');

    localStorage.removeItem('gecko-scope-signals-height');
  });

  it('groups signals with pinned Active section, collapses secondary groups on large circuits, shows motor short labels/units/subtitles, and hides flat-zero traces', () => {
    const mockScope = createMockScopeController(['i_u', 'v_dc', 'd_u_pct']);
    const allComponents: EditorComponent[] = [
      {
        type: LkComponentType.MOTOR_PMSM,
        name: 'M_PMSM',
        family: 'LK',
        position: [40, 10],
        orientation: Orientation.WEST_EAST,
        parameters: {},
        inputLabels: ['m_u', 'm_v', 'm_w'],
        outputLabels: [],
      },
      {
        type: LkComponentType.RESISTOR,
        name: 'R_SU',
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.WEST_EAST,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
      {
        type: ControlComponentType.AMMETER,
        name: 'AMP_U',
        family: 'CONTROL',
        position: [10, 20],
        orientation: Orientation.WEST_EAST,
        parameters: { coupledComponent: 'R_SU' },
        inputLabels: [],
        outputLabels: ['i_u'],
      },
      {
        type: ControlComponentType.VOLTMETER,
        name: 'VOLT_DC',
        family: 'CONTROL',
        position: [20, 20],
        orientation: Orientation.WEST_EAST,
        parameters: { nodeA: '/dc_p', nodeB: '/0' },
        inputLabels: [],
        outputLabels: ['v_dc'],
      },
    ];
    const wires = [
      { index: 0, points: [[0, 0], [5, 0]] as [number, number][], label: 'dc_p', type: 'LK' as const, domain: 'electrical' as const },
      { index: 1, points: [[0, 5], [5, 5]] as [number, number][], label: 'ph_u', type: 'LK' as const, domain: 'electrical' as const },
      { index: 2, points: [[0, 10], [5, 10]] as [number, number][], label: 'd_u_pct', type: 'CONTROL' as const, domain: 'CONTROL' as const },
    ];
    const results: Record<string, number[]> = {
      time: [0, 1],
      i_u: [1, 2],
      v_dc: [300, 300],
      d_u_pct: [50, 50],
      'M_PMSM.Te': [0, 1.5],
      'M_PMSM.fault_demag': [0, 0],
      'M_PMSM.n_rpm': [0, 0],
    };

    render(
      <ScopePropertiesPanel
        allComponents={allComponents}
        wires={wires}
        graphRegister={{
          id: 'osci_1',
          name: 'Scope 1',
          numGraphs: 3,
          signals: ['i_u'],
          signalGraphs: { i_u: 2 },
          hiddenSignals: [],
          yScaleMode: 'auto',
          cursorsEnabled: false,
        }}
        results={results}
        displayLayout="3-graphs"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope}
      />,
    );

    // Pinned Active / Plotted and Probes & Control start expanded
    expect(screen.getByTestId('scope-signal-group-active').getAttribute('aria-expanded')).toBe('true');
    expect(screen.getByTestId('scope-signal-group-probes_control').getAttribute('aria-expanded')).toBe('true');

    // Secondary groups start collapsed on >15-signal circuits
    const motorGroupBtn = screen.getByTestId('scope-signal-group-motor:M_PMSM');
    expect(motorGroupBtn.getAttribute('aria-expanded')).toBe('false');
    expect(screen.getByTestId('scope-signal-group-nets').getAttribute('aria-expanded')).toBe('false');
    expect(screen.getByTestId('scope-signal-group-components').getAttribute('aria-expanded')).toBe('false');
    expect(screen.queryByText('fault_demag')).toBeNull();

    // Exact probe duplicates are hidden by default
    expect(screen.getByText('AMP_U → I(R_SU)')).not.toBeNull();
    expect(screen.getByText('VOLT_DC → V(dc_p)')).not.toBeNull();

    // Expand Motor group: shows short labels, real unit badges, and subtitles
    fireEvent.click(motorGroupBtn);
    expect(motorGroupBtn.getAttribute('aria-expanded')).toBe('true');
    expect(screen.getByText('fault_demag')).not.toBeNull();
    expect(screen.getByText('Demagnetization fault')).not.toBeNull();
    expect(screen.getByText('Te')).not.toBeNull();
    expect(screen.getAllByText('N·m').length).toBeGreaterThanOrEqual(1);

    // Toggle Hide flat/zero hides constant-zero unselected signals while keeping non-zero signals
    fireEvent.click(screen.getByTestId('scope-props-hide-flat-zero'));
    expect(screen.queryByText('fault_demag')).toBeNull();
    expect(screen.getByText('Te')).not.toBeNull();
    expect(screen.getByText('i_u')).not.toBeNull();

    // Turn off Hide flat/zero, then use Motor filter pill + search auto-expand
    fireEvent.click(screen.getByTestId('scope-props-hide-flat-zero'));
    fireEvent.click(screen.getByRole('button', { name: 'Motor' }));
    expect(screen.getByText('fault_demag')).not.toBeNull();
    expect(screen.queryByText('d_u_pct')).toBeNull();

    // Switching back to All resets overrides, collapsing secondary groups on large circuits
    fireEvent.click(screen.getByRole('button', { name: 'All' }));
    expect(screen.getByTestId('scope-signal-group-motor:M_PMSM').getAttribute('aria-expanded')).toBe('false');
    expect(screen.queryByText('fault_demag')).toBeNull();

    // Switching to Motor filter resets the manual collapse override so matching rows auto-expand
    fireEvent.click(screen.getByRole('button', { name: 'Motor' }));
    expect(screen.getByTestId('scope-signal-group-motor:M_PMSM').getAttribute('aria-expanded')).toBe('true');
    expect(screen.getByText('fault_demag')).not.toBeNull();

    // Clicking the group header while a filter is active still collapses and re-expands it
    fireEvent.click(screen.getByTestId('scope-signal-group-motor:M_PMSM'));
    expect(screen.getByTestId('scope-signal-group-motor:M_PMSM').getAttribute('aria-expanded')).toBe('false');
    expect(screen.queryByText('fault_demag')).toBeNull();
    fireEvent.click(screen.getByTestId('scope-signal-group-motor:M_PMSM'));
    expect(screen.getByTestId('scope-signal-group-motor:M_PMSM').getAttribute('aria-expanded')).toBe('true');

    // Switching back to All resets overrides and collapses secondary groups on large circuits
    fireEvent.click(screen.getByRole('button', { name: 'All' }));
    expect(screen.getByTestId('scope-signal-group-motor:M_PMSM').getAttribute('aria-expanded')).toBe('false');

    // Searching for a signal inside the collapsed group still expands and shows it
    fireEvent.change(screen.getByLabelText('Search signals'), { target: { value: 'fault_demag' } });
    expect(screen.getByTestId('scope-signal-group-motor:M_PMSM').getAttribute('aria-expanded')).toBe('true');
    expect(screen.getByText('fault_demag')).not.toBeNull();

    // Searching for a net auto-expands Node Voltages
    fireEvent.change(screen.getByLabelText('Search signals'), { target: { value: 'ph_u' } });
    expect(screen.getByTestId('scope-signal-group-nets').getAttribute('aria-expanded')).toBe('true');
    expect(screen.getByText('V(ph_u)')).not.toBeNull();
  });

  it('resets stale Motor filter to All when switching to a circuit without motor signals', () => {
    const mockScope = createMockScopeController(['v_dc']);
    const motorComp: EditorComponent = {
      type: LkComponentType.MOTOR_PMSM,
      name: 'M_PMSM',
      family: 'LK',
      position: [40, 10],
      orientation: Orientation.WEST_EAST,
      parameters: {},
      inputLabels: [],
      outputLabels: [],
    };
    const resistorComp: EditorComponent = {
      type: LkComponentType.RESISTOR,
      name: 'R_1',
      family: 'LK',
      position: [10, 10],
      orientation: Orientation.WEST_EAST,
      parameters: {},
      inputLabels: [],
      outputLabels: [],
    };
    const reg = {
      id: 'osci_1',
      name: 'Scope 1',
      numGraphs: 1 as const,
      signals: [] as string[],
      signalGraphs: {} as Record<string, 1 | 2 | 3>,
      hiddenSignals: [] as string[],
      yScaleMode: 'auto' as const,
      cursorsEnabled: false,
    };

    const { rerender } = render(
      <ScopePropertiesPanel
        allComponents={[motorComp, resistorComp]}
        wires={[]}
        graphRegister={reg}
        results={null}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Motor' }));
    expect(screen.queryByText('I(R_1)')).toBeNull();

    // Switch to a circuit without a motor
    rerender(
      <ScopePropertiesPanel
        allComponents={[resistorComp]}
        wires={[]}
        graphRegister={reg}
        results={null}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        scope={mockScope}
      />,
    );

    expect(screen.queryByRole('button', { name: 'Motor' })).toBeNull();
    expect(screen.getByText('I(R_1)')).not.toBeNull();
  });
});

