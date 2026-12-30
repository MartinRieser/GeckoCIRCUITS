// @vitest-environment jsdom
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { renderHook, act } from '@testing-library/react';
import { useEditor } from '../src/hooks/useEditor';
import { LkComponentType } from '../src/model/constants';

vi.mock('../src/api/client', () => ({
  apiBase: vi.fn().mockReturnValue('/api/v1'),
  backendOrigin: vi.fn().mockReturnValue(''),
  deleteCircuit: vi.fn().mockResolvedValue(undefined),
  getCatalog: vi.fn().mockResolvedValue({ types: [{ type: 1, name: 'Resistor', family: 'LK' }] }),
  getEditorModel: vi.fn().mockResolvedValue({
    circuitId: 'test-c1',
    modelVersion: 1,
    components: [],
    wires: [],
  }),
  uploadIpes: vi.fn().mockResolvedValue('test-c1'),
  uploadIpesBase64: vi.fn().mockResolvedValue('test-c1'),
  uploadIpesString: vi.fn().mockResolvedValue('test-c1'),
  subscribeCircuitChanges: vi.fn().mockReturnValue(() => {}),
  cancelSimulation: vi.fn().mockResolvedValue(undefined),
  pauseSimulation: vi.fn().mockResolvedValue({ simulationId: 'sim-run-1', status: 'PAUSED' }),
  resumeSimulation: vi.fn().mockResolvedValue({ simulationId: 'sim-run-1', status: 'RUNNING' }),
  setScriptBreakpoints: vi.fn().mockResolvedValue(undefined),
  debugStep: vi.fn().mockResolvedValue(undefined),
  debugResume: vi.fn().mockResolvedValue(undefined),
  getScriptDebugState: vi.fn().mockResolvedValue({ simulationId: 'sim-run-1', paused: false, blocks: [] }),
  getSimulationResults: vi.fn().mockResolvedValue({ t: [0, 1e-6], V_out: [0, 5] }),
  uploadNativeLibrary: vi.fn().mockResolvedValue({ status: 'ok', circuitId: 'test-c1', filename: 'libctrl.dll' }),
  fileToBase64: vi.fn().mockResolvedValue('AQID'),
  setGraphRegisters: vi.fn().mockResolvedValue({ modelVersion: 2 }),
  patchComponent: vi.fn().mockResolvedValue({ modelVersion: 2 }),
  deleteComponent: vi.fn().mockResolvedValue({ modelVersion: 2 }),
  deleteConnection: vi.fn().mockResolvedValue({ modelVersion: 2 }),
  undo: vi.fn().mockResolvedValue({ modelVersion: 2 }),
  redo: vi.fn().mockResolvedValue({ modelVersion: 2 }),
  submitSimulation: vi.fn().mockResolvedValue({ simulationId: 'sim-fail-1', status: 'RUNNING' }),
  streamSimulationProgress: vi.fn().mockImplementation((_simId, handlers) => {
    setTimeout(() => handlers.onSimError(), 0);
    return () => {};
  }),
  getSimulation: vi.fn().mockResolvedValue({
    simulationId: 'sim-fail-1',
    status: 'FAILED',
    errorMessage: 'Simulation failed: Numerical instability of switch states at t=0.0',
    warnings: ['Switch state oscillation'],
  }),
}));

describe('useEditor hook', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  async function renderEditor() {
    let hook: ReturnType<typeof renderHook<ReturnType<typeof useEditor>, unknown>> | null = null;
    await act(async () => {
      hook = renderHook(() => useEditor());
    });
    return hook!;
  }

  it('initializes with default idle state and null simulation', async () => {
    const { result } = await renderEditor();

    expect(result.current.state.mode).toBe('idle');
    expect(result.current.state.selection).toEqual([]);
    expect(result.current.state.ghost).toBeNull();
    expect(result.current.simState.status).toBeNull();
    expect(result.current.state.graphRegisters).toHaveLength(1);
    expect(result.current.state.graphRegisters[0].name).toBe('Osci 1');
  });

  it('adds, updates, and removes graph registers', async () => {
    const { result } = await renderEditor();

    act(() => {
      result.current.actions.addGraphRegister({
        id: 'osci_2',
        name: 'Control Loop Scope',
        numGraphs: 2,
        signals: ['v_err', 'duty'],
        signalGraphs: { v_err: 1, duty: 2 },
        hiddenSignals: [],
        yScaleMode: 'auto',
        cursorsEnabled: true,
      });
    });

    expect(result.current.state.graphRegisters).toHaveLength(2);
    const added = result.current.state.graphRegisters.find((r) => r.id === 'osci_2');
    expect(added?.name).toBe('Control Loop Scope');
    expect(added?.numGraphs).toBe(2);
    expect(added?.signals).toEqual(['v_err', 'duty']);

    // Update
    act(() => {
      result.current.actions.updateGraphRegister('osci_2', { numGraphs: 3, name: 'PID Signals' });
    });
    const updated = result.current.state.graphRegisters.find((r) => r.id === 'osci_2');
    expect(updated?.name).toBe('PID Signals');
    expect(updated?.numGraphs).toBe(3);

    // Remove
    act(() => {
      result.current.actions.removeGraphRegister('osci_2');
    });
    expect(result.current.state.graphRegisters.find((r) => r.id === 'osci_2')).toBeUndefined();
  });

  it('arms a component and enters placing mode, then cancels back to idle', async () => {
    const { result } = await renderEditor();

    await act(async () => {
      await result.current.actions.arm({
        type: LkComponentType.RESISTOR,
        name: 'Resistor',
        family: 'LK',
      });
    });

    expect(result.current.state.mode).toBe('placing');
    expect(result.current.state.ghost).not.toBeNull();
    expect(result.current.state.ghost?.type).toBe(LkComponentType.RESISTOR);

    act(() => {
      result.current.actions.cancel();
    });

    expect(result.current.state.mode).toBe('idle');
    expect(result.current.state.ghost).toBeNull();
  });

  it('toggles wire mode between idle and wiring', async () => {
    const { result } = await renderEditor();

    act(() => {
      result.current.actions.toggleWireMode();
    });
    expect(result.current.state.mode).toBe('wiring');

    act(() => {
      result.current.actions.toggleWireMode();
    });
    expect(result.current.state.mode).toBe('idle');
  });

  it('opens properties panel for a specific component', async () => {
    const { result } = await renderEditor();

    act(() => {
      result.current.actions.openProperties('R.1');
    });
    expect(result.current.state.panelFor).toBe('R.1');

    act(() => {
      result.current.actions.openProperties('');
    });
    expect(result.current.state.panelFor).toBe('');
  });

  it('surfaces simulation failure message in simState.errorMessage and state.status bar', async () => {
    const { result } = await renderEditor();

    await act(async () => {
      await result.current.actions.runSimulation();
      await new Promise((r) => setTimeout(r, 20));
    });

    expect(result.current.simState.status).toBe('FAILED');
    expect(result.current.simState.errorMessage).toContain('Numerical instability of switch states');
    expect(result.current.simState.warnings).toEqual(['Switch state oscillation']);
    expect(result.current.state.status).toContain('Simulation failed: Simulation failed: Numerical instability');
  });

  it('renames virtual probe traces in graph registers when renaming a component', async () => {
    const { result } = await renderEditor();

    // Configure graph register with virtual current and voltage probes
    act(() => {
      result.current.actions.updateGraphRegister(result.current.state.graphRegisters[0].id, {
        signals: ['I(L.1)', 'V(L.1)'],
        signalGraphs: { 'I(L.1)': 2, 'V(L.1)': 1 },
      });
    });

    expect(result.current.state.graphRegisters[0].signals).toEqual(['I(L.1)', 'V(L.1)']);

    // Rename component L.1 to L_filter
    act(() => {
      result.current.actions.rename('L.1', 'L_filter');
    });

    expect(result.current.state.graphRegisters[0].signals).toEqual(['I(L_filter)', 'V(L_filter)']);
    expect(result.current.state.graphRegisters[0].signalGraphs).toEqual({
      'I(L_filter)': 2,
      'V(L_filter)': 1,
    });
  });

  it('cleans up virtual probe traces from graph registers when deleting a component', async () => {
    const { result } = await renderEditor();

    act(() => {
      result.current.actions.updateGraphRegister(result.current.state.graphRegisters[0].id, {
        signals: ['I(L_filter)', 'V(L_filter)', 'V_dc'],
        signalGraphs: { 'I(L_filter)': 2, 'V(L_filter)': 1, V_dc: 1 },
      });
    });

    expect(result.current.state.graphRegisters[0].signals).toHaveLength(3);

    // Delete component L_filter
    act(() => {
      result.current.actions.deleteComponent('L_filter');
    });

    expect(result.current.state.graphRegisters[0].signals).toEqual(['V_dc']);
    expect(result.current.state.graphRegisters[0].signalGraphs).toEqual({ V_dc: 1 });
  });

  it('does not send speculative domain signals (Ploss, Tj, Phi) in simulation request unless configured', async () => {
    const { result } = await renderEditor();
    const { submitSimulation } = await import('../src/api/client');

    // Simulate clicking Run
    await act(async () => {
      await result.current.actions.runSimulation();
    });

    expect(submitSimulation).toHaveBeenCalled();
    const calls = vi.mocked(submitSimulation).mock.calls;
    const simReq = calls[calls.length - 1][0];
    const signals = simReq?.signals || [];

    // Should NOT contain unconfigured speculative domain signals that trigger DRC warnings
    expect(signals.some((s: string) => s.startsWith('Ploss_'))).toBe(false);
    expect(signals.some((s) => s.startsWith('Tj_'))).toBe(false);
    expect(signals.some((s) => s.startsWith('Phi_'))).toBe(false);
  });

  it('supports adding/removing signals on scope, fallback Osci 1 when removing last register, and setGraphRegisters', async () => {
    const { result } = await renderEditor();

    await act(async () => {
      await result.current.actions.addSignalToScope('0');
    });
    expect(result.current.state.graphRegisters[0].signals).toEqual([]);

    await act(async () => {
      await result.current.actions.addSignalToScope('I(L.1)');
    });
    expect(result.current.state.graphRegisters[0].signals).toEqual(['I(L.1)']);
    expect(result.current.state.status).toContain("Added 'I(L.1)'");

    await act(async () => {
      await result.current.actions.removeSignalFromScope('I(L.1)');
    });
    expect(result.current.state.graphRegisters[0].signals).toEqual([]);
    expect(result.current.state.status).toContain("Removed 'I(L.1)'");

    const onlyId = result.current.state.graphRegisters[0].id;
    await act(async () => {
      await result.current.actions.removeGraphRegister(onlyId);
    });
    expect(result.current.state.graphRegisters).toHaveLength(1);
    expect(result.current.state.graphRegisters[0].name).toBe('Osci 1');

    await act(async () => {
      await result.current.actions.setGraphRegisters([
        {
          id: 'osci_custom',
          name: 'Custom Osci',
          numGraphs: 2,
          signals: ['V_out'],
          signalGraphs: { V_out: 1 },
          hiddenSignals: [],
          yScaleMode: 'fixed',
          cursorsEnabled: false,
        },
      ]);
    });
    expect(result.current.state.graphRegisters[0].name).toBe('Custom Osci');
  });

  it('manages simulation lifecycle: progress, completion warnings, pause/resume/cancel, breakpoints, and debug step/resume', async () => {
    const api = await import('../src/api/client');
    let capturedHandlers: Parameters<typeof api.streamSimulationProgress>[1] | null = null;
    vi.mocked(api.submitSimulation).mockResolvedValueOnce({
      simulationId: 'sim-run-1',
      status: 'RUNNING',
      progress: 0,
      warnings: [],
    } as never);
    vi.mocked(api.streamSimulationProgress).mockImplementationOnce((_id, handlers) => {
      capturedHandlers = handlers;
      return () => {};
    });
    vi.mocked(api.getSimulation).mockResolvedValueOnce({
      simulationId: 'sim-run-1',
      status: 'COMPLETED',
      progress: 1,
      results: { t: [0, 1e-3], V_out: [0, 12] },
      warnings: ['Minor step clamp'],
    } as never);

    const { result } = await renderEditor();

    act(() => {
      result.current.actions.updateSimSettings({ tEnd: '10m', dt: '1u', solver: 'trapezoidal' });
      result.current.actions.toggleScriptBreakpoint('SCRIPT.1', 4);
      result.current.actions.toggleScriptBreakpoint('SCRIPT.1', 8);
      result.current.actions.toggleScriptBreakpoint('SCRIPT.1', 4);
    });
    expect(result.current.simState.scriptBreakpoints).toEqual({ 'SCRIPT.1': [8] });

    await act(async () => {
      await result.current.actions.runSimulation({ simulationTime: 0.01, timeStep: 1e-6, signals: ['V_out', '0'] });
    });

    expect(result.current.simState.status).toBe('RUNNING');
    act(() => {
      capturedHandlers?.onProgress?.(0.5, 0.005, 0.01);
      capturedHandlers?.onDebugPaused?.({
        blockName: 'SCRIPT.1',
        line: 8,
        time: 0.005,
        dt: 1e-6,
        variables: { x: 1 },
        inputs: [],
        outputs: [],
      });
    });
    expect(result.current.simState.progress).toBe(0.5);
    expect(result.current.simState.debugPause?.line).toBe(8);

    await act(async () => {
      await result.current.actions.pauseSimulation();
    });
    expect(result.current.simState.status).toBe('PAUSED');

    await act(async () => {
      await result.current.actions.debugStep();
      await result.current.actions.debugResume();
      await result.current.actions.resumeSimulation();
    });
    expect(api.debugStep).toHaveBeenCalledWith('sim-run-1');
    expect(api.debugResume).toHaveBeenCalledWith('sim-run-1');
    expect(result.current.simState.status).toBe('RUNNING');

    await act(async () => {
      capturedHandlers?.onComplete?.();
      await new Promise((r) => setTimeout(r, 10));
    });
    expect(result.current.simState.status).toBe('COMPLETED');
    expect(result.current.simState.results).toEqual({ t: [0, 1e-3], V_out: [0, 12] });
    expect(result.current.state.status).toContain('1 warning');

    await act(async () => {
      await result.current.actions.cancelSimulation();
    });
    expect(result.current.simState.status).toBe('CANCELLED');
  });

  it('attaches a native library and updates component libraryPath', async () => {
    const { result } = await renderEditor();
    const dll = new File(['MZ'], 'ctrl.dll');
    await act(async () => {
      await result.current.actions.attachNativeLibrary('C_BLOCK.1', dll);
    });
    expect(result.current.state.status).toContain("Attached native library 'ctrl.dll'");
  });

  it('uses desktop disk paths for native libraries without staging a flat upload', async () => {
    const api = await import('../src/api/client');
    vi.mocked(api.getEditorModel).mockResolvedValueOnce({
      circuitId: 'test-c1',
      modelVersion: 1,
      filename: 'circuit.ipes',
      filePath: 'C:\\proj\\demo\\circuit.ipes',
      dpix: 16,
      components: [],
      wires: [],
    });
    const { result } = await renderEditor();
    vi.mocked(api.uploadNativeLibrary).mockClear();
    vi.mocked(api.patchComponent).mockClear();

    const ok = await act(async () =>
      result.current.actions.attachNativeLibrary('C_BLOCK.1', {
        name: 'ctrl.dll',
        base64: 'AQID',
        path: 'C:\\proj\\demo\\build\\ctrl.dll',
      }),
    );

    expect(ok).toBe(true);
    expect(api.uploadNativeLibrary).not.toHaveBeenCalled();
    expect(api.patchComponent).toHaveBeenCalledWith('test-c1', 'C_BLOCK.1', {
      parameters: { libraryPath: 'build/ctrl.dll' },
    });
    expect(result.current.state.status).toContain("Attached native library 'build/ctrl.dll'");
  });

  it('suppresses matching local mutation WebSocket echoes while flushing concurrent external MCP edits', async () => {
    const api = await import('../src/api/client');
    let wsOnMessage: ((msg: { circuitId: string; modelVersion: number; operation: string; payload: unknown }) => void) | null = null;
    vi.mocked(api.subscribeCircuitChanges).mockImplementation((_cid, onMessage) => {
      wsOnMessage = onMessage;
      return () => {};
    });

    const { result } = await renderEditor();
    const circuitId = result.current.state.circuitId!;
    const refreshCallsBefore = vi.mocked(api.getEditorModel).mock.calls.length;

    let resolvePatch!: (v: unknown) => void;
    vi.mocked(api.patchComponent).mockImplementationOnce(
      () =>
        new Promise((res) => {
          resolvePatch = res;
        }) as never,
    );

    // Start local mutation that will resolve to modelVersion 7
    let patchPromise!: Promise<void>;
    act(() => {
      patchPromise = result.current.actions.setParameter('R.1', 'param0', 42);
    });

    // Simulate a concurrent external MCP edit (v6) AND our own echo (v7) arriving while local REST is in flight
    act(() => {
      wsOnMessage?.({
        circuitId,
        modelVersion: 6,
        operation: 'patchComponent',
        payload: { name: 'L.1' },
      });
      wsOnMessage?.({
        circuitId,
        modelVersion: 7,
        operation: 'patchComponent',
        payload: { name: 'R.1' },
      });
    });

    // Neither should have triggered an external activity entry before local mutation settles
    expect(result.current.agentActivity.entries).toHaveLength(0);

    await act(async () => {
      resolvePatch({
        circuitId,
        modelVersion: 7,
        operation: 'patchComponent',
        payload: {
          type: 1,
          name: 'R.1',
          uid: 1,
          position: [10, 10],
          orientation: 502,
          parameters: { param0: 42 },
        },
      });
      await patchPromise;
    });

    // Only the external v6 edit should be recorded and trigger a refresh; our own v7 echo is suppressed
    expect(result.current.agentActivity.entries).toHaveLength(1);
    expect(result.current.agentActivity.entries[0].modelVersion).toBe(6);
    expect(result.current.agentActivity.entries[0].summary).toContain('L.1');
    expect(vi.mocked(api.getEditorModel).mock.calls.length).toBe(refreshCallsBefore + 1);

    // Subsequent late echo for another local mutation (v8) after settling is also suppressed
    vi.mocked(api.patchComponent).mockResolvedValueOnce({
      circuitId,
      modelVersion: 8,
      operation: 'patchComponent',
      payload: {
        type: 1,
        name: 'R.1',
        uid: 1,
        position: [10, 10],
        orientation: 502,
        parameters: { param0: 99 },
      },
    } as never);
    const refreshCallsAfterExternal = vi.mocked(api.getEditorModel).mock.calls.length;
    await act(async () => {
      await result.current.actions.setParameter('R.1', 'param0', 99);
      wsOnMessage?.({
        circuitId,
        modelVersion: 8,
        operation: 'patchComponent',
        payload: { name: 'R.1' },
      });
    });
    expect(result.current.agentActivity.entries).toHaveLength(1);
    expect(vi.mocked(api.getEditorModel).mock.calls.length).toBe(refreshCallsAfterExternal);
  });

  it('tracks and clears scriptCompileErrors across local patches, WS updates, and undo', async () => {
    const api = await import('../src/api/client');
    let wsOnMessage: ((msg: { circuitId: string; modelVersion: number; operation: string; payload: unknown; compileError?: string | null }) => void) | null = null;
    vi.mocked(api.subscribeCircuitChanges).mockImplementation((_cid, onMessage) => {
      wsOnMessage = onMessage;
      return () => {};
    });
    vi.mocked(api.getEditorModel).mockResolvedValueOnce({
      circuitId: 'c-script',
      modelVersion: 1,
      filename: 'script.ipes',
      dpix: 16,
      worksheetSize: '100x100',
      components: [
        {
          type: 1016,
          family: 'CONTROL',
          name: 'CTRL_MCU',
          position: [10, 10],
          orientation: 502,
          parameters: { sourceCode: 'yOUT[0] = xIN[0];', anzXIN: 1, anzYOUT: 1 },
          inputLabels: ['u'],
          outputLabels: ['y'],
        },
      ],
      connections: [],
      graphRegisters: [],
    } as never);

    const { result } = await renderEditor();
    const circuitId = result.current.state.circuitId!;

    // Local patch sets compile error
    vi.mocked(api.patchComponent).mockResolvedValueOnce({
      circuitId,
      modelVersion: 2,
      operation: 'patchComponent',
      compileError: "Unknown function 'badFn' at line 1",
      payload: {
        type: 1016,
        name: 'CTRL_MCU',
        position: [10, 10],
        orientation: 502,
        parameters: { sourceCode: 'yOUT[0] = badFn();' },
      },
    } as never);

    await act(async () => {
      await result.current.actions.patchParameters('CTRL_MCU', { sourceCode: 'yOUT[0] = badFn();' });
    });
    expect(result.current.scriptCompileErrors['CTRL_MCU']).toBe("Unknown function 'badFn' at line 1");

    // Local valid patch clears compile error
    vi.mocked(api.patchComponent).mockResolvedValueOnce({
      circuitId,
      modelVersion: 3,
      operation: 'patchComponent',
      payload: {
        type: 1016,
        name: 'CTRL_MCU',
        position: [10, 10],
        orientation: 502,
        parameters: { sourceCode: 'yOUT[0] = xIN[0];' },
      },
    } as never);

    await act(async () => {
      await result.current.actions.setParameter('CTRL_MCU', 'sourceCode', 'yOUT[0] = xIN[0];');
    });
    expect(result.current.scriptCompileErrors['CTRL_MCU']).toBeUndefined();

    // External WS patchComponent sets compile error
    act(() => {
      wsOnMessage?.({
        circuitId,
        modelVersion: 4,
        operation: 'patchComponent',
        compileError: "Unknown function 'wsBad' at line 3",
        payload: { name: 'CTRL_MCU' },
      });
    });
    expect(result.current.scriptCompileErrors['CTRL_MCU']).toBe("Unknown function 'wsBad' at line 3");

    // Undo clears stale compile error
    vi.mocked(api.undo).mockResolvedValueOnce({
      circuitId,
      modelVersion: 5,
      operation: 'undo',
    } as never);
    await act(async () => {
      await result.current.actions.undo();
    });
    expect(result.current.scriptCompileErrors).toEqual({});
  });

  it('falls back to cached recent content when /local-fs/read-ipes returns 404', async () => {
    const api = await import('../src/api/client');
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.endsWith('/local-fs/read-ipes')) {
        return new Response(JSON.stringify({ message: 'File not found' }), { status: 404 });
      }
      throw new Error(`Unexpected fetch URL: ${url}`);
    });

    const { result } = await renderEditor();
    vi.mocked(api.uploadIpesBase64).mockClear();

    await act(async () => {
      await result.current.actions.openRecent({
        id: 'recent-missing',
        name: 'missing.ipes',
        filePath: 'C:\\proj\\missing.ipes',
        timestamp: Date.now(),
        content: 'QUJD',
      });
    });

    expect(api.uploadIpesBase64).toHaveBeenCalledWith(
      'QUJD',
      'missing.ipes',
      'C:\\proj\\missing.ipes',
    );
    vi.restoreAllMocks();
  });
});
