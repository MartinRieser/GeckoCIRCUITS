// @vitest-environment jsdom
import { describe, it, expect, vi } from 'vitest';
import { renderHook, act } from '@testing-library/react';
import { useScopeController } from '../src/simulation/useScopeController';
import type { EditorComponent } from '../src/model/types';
import { ControlComponentType } from '../src/model/constants';

describe('useScopeController hook', () => {
  const dummyComponents: EditorComponent[] = [
    {
      type: ControlComponentType.SCOPE,
      family: 'CONTROL',
      name: 'SCOPE.1',
      position: [0, 0],
      orientation: 502,
      parameters: {},
      inputLabels: ['v_out'],
      outputLabels: [],
    },
  ];

  const dummyResults = {
    time: [0, 0.001, 0.002, 0.003, 0.004, 0.005],
    v_out: [0, 2.5, 5.0, 7.5, 10.0, 10.0],
    i_in: [0, 1.0, 2.0, 1.5, 1.0, 0.5],
  };

  it('initializes with default values when results are null', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: null,
      }),
    );

    expect(result.current.signalNames).toEqual([]);
    expect(result.current.timeArray).toEqual([]);
    expect(result.current.cursorsEnabled).toBe(false);
    expect(result.current.cursorMeasurements).toBeNull();
    expect(result.current.view).toBeNull();
  });

  it('maps signals and computes time division correctly', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: dummyComponents,
        selectedScope: 'all',
      }),
    );

    expect(result.current.signalNames).toEqual(['v_out', 'i_in']);
    expect(result.current.timeArray).toHaveLength(6);
    expect(result.current.dataT0).toBe(0);
    expect(result.current.dataT1).toBe(0.005);
    expect(result.current.timePerDiv).toBeCloseTo(0.0005);
  });

  it('filters scopeChannelNames when a specific scope is selected', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: dummyComponents,
        selectedScope: 'SCOPE.1',
      }),
    );

    expect(result.current.scopeChannelNames).toEqual(['v_out']);
  });

  it('handles zooming, panning, and fitting the view window', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
      }),
    );

    // Zoom at midpoint
    act(() => {
      result.current.zoomAt(2.0, 0.5);
    });
    expect(result.current.view).not.toBeNull();

    // Pan
    act(() => {
      result.current.pan(0.1);
    });
    expect(result.current.view).not.toBeNull();

    // Fit resets to null
    act(() => {
      result.current.fit();
    });
    expect(result.current.view).toBeNull();
  });

  it('toggles signal visibility in hiddenSignals', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
      }),
    );

    expect(result.current.hiddenSignals['v_out']).toBeUndefined();

    act(() => {
      result.current.toggleSignal('v_out');
    });
    expect(result.current.hiddenSignals['v_out']).toBe(true);

    act(() => {
      result.current.toggleSignal('v_out');
    });
    expect(result.current.hiddenSignals['v_out']).toBe(false);
  });

  it('manages cursor presets, clearing, and active cursor toggling', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
      }),
    );

    act(() => {
      result.current.setCursorPreset();
    });

    expect(result.current.cursorsEnabled).toBe(true);
    expect(result.current.cursorA).toBe(1); // 6 * 0.25 = 1
    expect(result.current.cursorB).toBe(4); // 6 * 0.75 = 4

    // Measurements are computed
    expect(result.current.cursorMeasurements).not.toBeNull();
    const m = result.current.cursorMeasurements!;
    expect(m.timeA).toBe(0.001);
    expect(m.timeB).toBe(0.004);
    expect(m.dt).toBeCloseTo(0.003);
    expect(m.freq).toBeCloseTo(1 / 0.003);

    const vOutChannel = m.channels.find((c) => c.name === 'v_out');
    expect(vOutChannel).toBeDefined();
    expect(vOutChannel!.valA).toBe(2.5);
    expect(vOutChannel!.valB).toBe(10.0);
    expect(vOutChannel!.delta).toBe(7.5);

    // Switch active cursor
    act(() => {
      result.current.setActiveCursor('B');
    });
    expect(result.current.activeCursor).toBe('B');

    // Clear cursors
    act(() => {
      result.current.clearCursors();
    });
    expect(result.current.cursorsEnabled).toBe(false);
    expect(result.current.cursorA).toBeNull();
    expect(result.current.cursorB).toBeNull();
    expect(result.current.cursorMeasurements).toBeNull();
  });

  it('automatically enables cursors when setting cursorA, cursorB, or calling setCursor', () => {
    const onSetParameter = vi.fn();
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: dummyComponents,
        selectedScope: 'SCOPE.1',
        onSetParameter,
      }),
    );

    expect(result.current.cursorsEnabled).toBe(false);
    expect(result.current.cursorMeasurements).toBeNull();

    // Setting cursor A directly enables cursors
    act(() => {
      result.current.setCursorA(2);
    });
    expect(result.current.cursorsEnabled).toBe(true);
    expect(result.current.cursorA).toBe(2);
    expect(result.current.cursorMeasurements).not.toBeNull();
    expect(result.current.cursorMeasurements?.timeA).toBe(0.002);
    expect(onSetParameter).toHaveBeenCalledWith('SCOPE.1', 'cursorsEnabled', true);

    // Setting cursor B via setCursor maintains enabled and computes delta
    act(() => {
      result.current.setCursor('B', 4);
    });
    expect(result.current.cursorsEnabled).toBe(true);
    expect(result.current.cursorB).toBe(4);
    expect(result.current.cursorMeasurements?.timeB).toBe(0.004);
    expect(result.current.cursorMeasurements?.dt).toBeCloseTo(0.002);

    // Clearing cursors disables cursors and persists false
    act(() => {
      result.current.clearCursors();
    });
    expect(result.current.cursorsEnabled).toBe(false);
    expect(result.current.cursorA).toBeNull();
    expect(result.current.cursorB).toBeNull();
    expect(result.current.cursorMeasurements).toBeNull();
    expect(onSetParameter).toHaveBeenCalledWith('SCOPE.1', 'cursorsEnabled', false);
  });

  it('allows switching drawerTab', () => {
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
      }),
    );

    expect(result.current.drawerTab).toBeNull();

    act(() => {
      result.current.setDrawerTab('fft');
    });
    expect(result.current.drawerTab).toBe('fft');

    act(() => {
      result.current.setDrawerTab('losses');
    });
    expect(result.current.drawerTab).toBe('losses');

    act(() => {
      result.current.setDrawerTab(null);
    });
    expect(result.current.drawerTab).toBeNull();
  });

  it('loads persisted per-scope settings and resets them symmetrically when switching scopes', () => {
    const scopeWithSettings: EditorComponent = {
      ...dummyComponents[0],
      name: 'SCOPE.A',
      parameters: { yScaleMode: 'auto', hiddenSignals: 'v_out', cursorsEnabled: true },
    };
    const scopeWithoutSettings: EditorComponent = {
      ...dummyComponents[0],
      name: 'SCOPE.B',
      parameters: {},
    };

    const props = { results: dummyResults, components: [scopeWithSettings, scopeWithoutSettings] };
    const { result, rerender } = renderHook(
      (selectedScope: string) => useScopeController({ ...props, selectedScope }),
      { initialProps: 'SCOPE.A' },
    );

    // Persisted settings of SCOPE.A are applied
    expect(result.current.yScaleMode).toBe('auto');
    expect(result.current.hiddenSignals).toEqual({ v_out: true });
    expect(result.current.cursorsEnabled).toBe(true);

    // Switching to SCOPE.B, which has no saved values, resets every
    // per-scope setting to its default instead of leaking SCOPE.A's state
    rerender('SCOPE.B');
    expect(result.current.yScaleMode).toBe('fixed');
    expect(result.current.hiddenSignals).toEqual({});
    expect(result.current.cursorsEnabled).toBe(false);

    // Switching back re-applies the persisted values
    rerender('SCOPE.A');
    expect(result.current.yScaleMode).toBe('auto');
    expect(result.current.hiddenSignals).toEqual({ v_out: true });
    expect(result.current.cursorsEnabled).toBe(true);
  });

  it('accepts legacy string cursorsEnabled values from persisted parameters', () => {
    const scopeWithStringFlag: EditorComponent = {
      ...dummyComponents[0],
      name: 'SCOPE.C',
      parameters: { cursorsEnabled: 'true' },
    };
    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: [scopeWithStringFlag],
        selectedScope: 'SCOPE.C',
      }),
    );
    expect(result.current.cursorsEnabled).toBe(true);
  });

  it('preserves hiddenSignals when toggling cursors on and off', () => {
    const onSetParameter = vi.fn();
    const scopeComponent: EditorComponent = {
      ...dummyComponents[0],
      name: 'SCOPE.1',
      parameters: {},
    };

    const { result, rerender } = renderHook(
      (comps: EditorComponent[]) =>
        useScopeController({
          results: dummyResults,
          components: comps,
          selectedScope: 'SCOPE.1',
          onSetParameter,
        }),
      { initialProps: [scopeComponent] },
    );

    expect(result.current.hiddenSignals).toEqual({});

    // Toggle signal 'v_out'
    act(() => {
      result.current.toggleSignal('v_out');
    });
    expect(result.current.hiddenSignals).toEqual({ v_out: true });
    expect(onSetParameter).toHaveBeenCalledWith('SCOPE.1', 'hiddenSignals', 'v_out');

    // Turn cursors on via setCursorPreset
    act(() => {
      result.current.setCursorPreset();
    });
    expect(result.current.cursorsEnabled).toBe(true);
    expect(result.current.hiddenSignals).toEqual({ v_out: true });

    // Simulate parent re-rendering with updated cursorsEnabled before or without hiddenSignals in props
    rerender([
      {
        ...scopeComponent,
        parameters: { cursorsEnabled: true },
      },
    ]);
    expect(result.current.cursorsEnabled).toBe(true);
    expect(result.current.hiddenSignals).toEqual({ v_out: true });

    // Turn cursors off via clearCursors
    act(() => {
      result.current.clearCursors();
    });
    expect(result.current.cursorsEnabled).toBe(false);
    expect(result.current.hiddenSignals).toEqual({ v_out: true });

    // Simulate parent re-rendering with cursorsEnabled: false
    rerender([
      {
        ...scopeComponent,
        parameters: { cursorsEnabled: false },
      },
    ]);
    expect(result.current.cursorsEnabled).toBe(false);
    expect(result.current.hiddenSignals).toEqual({ v_out: true });
  });

  it('synchronizes settings and persists cursor/visibility changes for GraphRegister', () => {
    const onUpdateGraphRegister = vi.fn();
    const reg1 = {
      id: 'osci_1',
      name: 'Osci 1',
      numGraphs: 2 as const,
      signals: ['i_in', 'v_out'],
      signalGraphs: { i_in: 1 as const, v_out: 2 as const },
      hiddenSignals: ['v_out'],
      yScaleMode: 'auto' as const,
      cursorsEnabled: true,
    };

    const { result } = renderHook(() =>
      useScopeController({
        results: dummyResults,
        components: [],
        selectedScope: 'Osci 1',
        graphRegister: reg1,
        onUpdateGraphRegister,
      }),
    );

    expect(result.current.scopeChannelNames).toEqual(['i_in', 'v_out']);
    expect(result.current.yScaleMode).toBe('auto');
    expect(result.current.hiddenSignals).toEqual({ v_out: true });
    expect(result.current.cursorsEnabled).toBe(true);
    expect(result.current.cursorA).toBe(1);
    expect(result.current.cursorB).toBe(4);

    act(() => {
      result.current.toggleSignal('i_in');
    });
    expect(onUpdateGraphRegister).toHaveBeenCalledWith({
      hiddenSignals: expect.arrayContaining(['v_out', 'i_in']),
    });

    act(() => {
      result.current.clearCursors();
    });
    expect(onUpdateGraphRegister).toHaveBeenCalledWith({ cursorsEnabled: false });
  });

  it('applies GraphRegister defaultTStart / defaultTEnd zoom window and resets on fit()', () => {
    const results = {
      time: [0, 0.05, 0.1, 0.2, 0.20025, 0.2005, 0.25],
      sig: [0, 1, 2, 3, 4, 5, 6],
    };
    const { result } = renderHook(() =>
      useScopeController({
        results,
        graphRegister: {
          id: 'osci_3',
          name: 'Switching',
          numGraphs: 1,
          signals: ['sig'],
          signalGraphs: { sig: 1 },
          hiddenSignals: [],
          yScaleMode: 'auto',
          cursorsEnabled: false,
          defaultTStart: 0.2,
          defaultTEnd: 0.2005,
        },
      }),
    );

    expect(result.current.view).toEqual({ start: 0.2, end: 0.2005 });

    act(() => {
      result.current.fit();
    });
    expect(result.current.view).toBeNull();
  });

  it('preserves manual zoom when same-tab GraphRegister properties change', () => {
    const results = {
      time: [0, 0.05, 0.1, 0.2, 0.25],
      sig: [0, 1, 2, 3, 4],
    };
    const { result, rerender } = renderHook(
      ({ hiddenSignals }) =>
        useScopeController({
          results,
          graphRegister: {
            id: 'osci_3',
            name: 'Switching',
            numGraphs: 1,
            signals: ['sig'],
            signalGraphs: { sig: 1 },
            hiddenSignals,
            yScaleMode: 'auto',
            cursorsEnabled: false,
            defaultTStart: 0.2,
            defaultTEnd: 0.25,
          },
        }),
      { initialProps: { hiddenSignals: [] as string[] } },
    );

    act(() => {
      result.current.setView({ start: 0.05, end: 0.1 });
    });
    expect(result.current.view).toEqual({ start: 0.05, end: 0.1 });

    rerender({ hiddenSignals: ['sig'] });
    expect(result.current.view).toEqual({ start: 0.05, end: 0.1 });
  });

  it('resets view to full fit when switching to a tab without a saved default zoom window', () => {
    const results = {
      time: [0, 0.05, 0.1, 0.2, 0.25],
      sig: [0, 1, 2, 3, 4],
    };
    const tabWithDefault = {
      id: 'osci_switching',
      name: 'Switching',
      numGraphs: 1 as const,
      signals: ['sig'],
      signalGraphs: { sig: 1 as const },
      hiddenSignals: [] as string[],
      yScaleMode: 'auto' as const,
      cursorsEnabled: false,
      defaultTStart: 0.2 as number | undefined,
      defaultTEnd: 0.25 as number | undefined,
    };
    const tabWithoutDefault = {
      id: 'osci_overview',
      name: 'Overview',
      numGraphs: 1 as const,
      signals: ['sig'],
      signalGraphs: { sig: 1 as const },
      hiddenSignals: [] as string[],
      yScaleMode: 'auto' as const,
      cursorsEnabled: false,
      defaultTStart: undefined as number | undefined,
      defaultTEnd: undefined as number | undefined,
    };
    const { result, rerender } = renderHook(
      ({ graphRegister }) => useScopeController({ results, graphRegister }),
      { initialProps: { graphRegister: tabWithDefault } },
    );

    expect(result.current.view).toEqual({ start: 0.2, end: 0.25 });

    rerender({ graphRegister: tabWithoutDefault });
    expect(result.current.view).toBeNull();
  });
});

