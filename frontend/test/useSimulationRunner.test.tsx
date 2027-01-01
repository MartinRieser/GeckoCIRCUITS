// @vitest-environment jsdom
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { renderHook, act } from '@testing-library/react';
import * as api from '../src/api/client';
import { useSimulationRunner } from '../src/hooks/useSimulationRunner';
import type { EditorState } from '../src/model/store';
import type { SimulationResponse } from '../src/model/types';

vi.mock('../src/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../src/api/client')>();
  return {
    ...actual,
    submitSimulation: vi.fn(),
    getSimulation: vi.fn(),
    getSimulationResults: vi.fn(),
    getSimulationResultsBinary: vi.fn(),
    continueSimulation: vi.fn(),
    streamSimulationProgress: vi.fn(),
    cancelSimulation: vi.fn().mockResolvedValue(undefined),
    getScriptDebugState: vi.fn().mockResolvedValue(null),
  };
});

function makeStateRef(): { current: EditorState } {
  return {
    current: {
      circuitId: 'c1',
      filename: 'test.ipes',
      components: [],
      wires: [],
      selectedIds: new Set<string>(),
      graphRegisters: [],
    } as unknown as EditorState,
  };
}

describe('useSimulationRunner recovery & canContinue defaults', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('defaults canContinue to false when omitted by the backend response', async () => {
    const dispatch = vi.fn();
    const stateRef = makeStateRef();
    let completeCb: (() => void) | undefined;

    vi.mocked(api.submitSimulation).mockResolvedValue({
      simulationId: 'sim-1',
      status: 'RUNNING',
    } as unknown as SimulationResponse);
    vi.mocked(api.streamSimulationProgress).mockImplementation((_id, handlers) => {
      completeCb = handlers.onComplete;
      return () => {};
    });
    vi.mocked(api.getSimulation).mockResolvedValue({
      simulationId: 'sim-1',
      status: 'COMPLETED',
      results: { time: [0, 1], v: [0, 5] },
      warnings: [],
      // canContinue intentionally omitted
    } as unknown as SimulationResponse);

    const { result } = renderHook(() => useSimulationRunner({ stateRef, dispatch }));

    await act(async () => {
      await result.current.runSimulation({ simulationTime: 0.01, timeStep: 1e-6 });
    });
    await act(async () => {
      completeCb?.();
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(result.current.simState.status).toBe('COMPLETED');
    expect(result.current.simState.canContinue).toBe(false);
    expect(api.getSimulation).toHaveBeenCalledWith('sim-1', { includeResults: false });
  });

  it('fetches binary waveforms when slim status response omits results', async () => {
    const dispatch = vi.fn();
    const stateRef = makeStateRef();
    let completeCb: (() => void) | undefined;

    vi.mocked(api.submitSimulation).mockResolvedValue({
      simulationId: 'sim-bin-1',
      status: 'RUNNING',
    } as unknown as SimulationResponse);
    vi.mocked(api.streamSimulationProgress).mockImplementation((_id, handlers) => {
      completeCb = handlers.onComplete;
      return () => {};
    });
    vi.mocked(api.getSimulation).mockResolvedValue({
      simulationId: 'sim-bin-1',
      status: 'COMPLETED',
      warnings: [],
      canContinue: true,
    } as unknown as SimulationResponse);
    vi.mocked(api.getSimulationResultsBinary).mockResolvedValue({
      signals: ['time', 'v'],
      sampleCount: 2,
      originalSampleCount: 2,
      decimated: false,
      precision: 'f32',
      data: {
        time: new Float32Array([0, 1]),
        v: new Float32Array([0, 5]),
      },
    });

    const { result } = renderHook(() => useSimulationRunner({ stateRef, dispatch }));

    await act(async () => {
      await result.current.runSimulation({ simulationTime: 0.01, timeStep: 1e-6 });
    });
    await act(async () => {
      completeCb?.();
      await Promise.resolve();
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(api.getSimulation).toHaveBeenCalledWith('sim-bin-1', { includeResults: false });
    expect(api.getSimulationResultsBinary).toHaveBeenCalledWith('sim-bin-1', { precision: 'f32' });
    expect(api.getSimulationResults).not.toHaveBeenCalled();
    expect(result.current.simState.results).toEqual({ time: [0, 1], v: [0, 5] });
  });

  it('re-attaches SSE when continueSimulation errors but server is RUNNING', async () => {
    const dispatch = vi.fn();
    const stateRef = makeStateRef();
    let completeCb: (() => void) | undefined;

    vi.mocked(api.submitSimulation).mockResolvedValue({
      simulationId: 'sim-2',
      status: 'RUNNING',
    } as unknown as SimulationResponse);
    vi.mocked(api.streamSimulationProgress).mockImplementation((_id, handlers) => {
      completeCb = handlers.onComplete;
      return () => {};
    });
    vi.mocked(api.getSimulation).mockResolvedValueOnce({
      simulationId: 'sim-2',
      status: 'TIMED_OUT',
      canContinue: true,
      simulatedTime: 0.01,
      targetTime: 0.02,
      results: { time: [0, 0.01], v: [0, 2] },
    } as unknown as SimulationResponse);

    const { result } = renderHook(() => useSimulationRunner({ stateRef, dispatch }));

    await act(async () => {
      await result.current.runSimulation({ simulationTime: 0.02, timeStep: 1e-6 });
    });
    await act(async () => {
      completeCb?.();
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(result.current.simState.status).toBe('TIMED_OUT');
    expect(result.current.simState.progress).toBeCloseTo(0.5);

    vi.mocked(api.continueSimulation).mockRejectedValueOnce(new Error('Network timeout'));
    vi.mocked(api.getSimulation).mockResolvedValueOnce({
      simulationId: 'sim-2',
      status: 'RUNNING',
      canContinue: true,
      simulatedTime: 0.012,
      targetTime: 0.02,
    } as unknown as SimulationResponse);

    const callsBefore = vi.mocked(api.streamSimulationProgress).mock.calls.length;
    await act(async () => {
      await result.current.continueSimulation(undefined, 120);
    });

    expect(result.current.simState.status).toBe('RUNNING');
    expect(vi.mocked(api.streamSimulationProgress).mock.calls.length).toBe(callsBefore + 1);
    expect(dispatch).toHaveBeenCalledWith(
      expect.objectContaining({
        type: 'STATUS',
        status: expect.stringMatching(/tracking resumed/i),
      }),
    );
  });

  it('restores fractional progress when continueSimulation fails and server is TIMED_OUT', async () => {
    const dispatch = vi.fn();
    const stateRef = makeStateRef();
    let completeCb: (() => void) | undefined;

    vi.mocked(api.submitSimulation).mockResolvedValue({
      simulationId: 'sim-3',
      status: 'RUNNING',
    } as unknown as SimulationResponse);
    vi.mocked(api.streamSimulationProgress).mockImplementation((_id, handlers) => {
      completeCb = handlers.onComplete;
      return () => {};
    });
    vi.mocked(api.getSimulation).mockResolvedValueOnce({
      simulationId: 'sim-3',
      status: 'TIMED_OUT',
      canContinue: true,
      simulatedTime: 0.01,
      targetTime: 0.02,
      results: { time: [0, 0.01], v: [0, 2] },
    } as unknown as SimulationResponse);

    const { result } = renderHook(() => useSimulationRunner({ stateRef, dispatch }));

    await act(async () => {
      await result.current.runSimulation({ simulationTime: 0.02, timeStep: 1e-6 });
    });
    await act(async () => {
      completeCb?.();
      await Promise.resolve();
      await Promise.resolve();
    });

    vi.mocked(api.continueSimulation).mockRejectedValueOnce(new Error('Busy'));
    vi.mocked(api.getSimulation).mockResolvedValueOnce({
      simulationId: 'sim-3',
      status: 'TIMED_OUT',
      canContinue: true,
      simulatedTime: 0.015,
      targetTime: 0.02,
    } as unknown as SimulationResponse);

    await act(async () => {
      await result.current.continueSimulation(undefined, 120);
    });

    expect(result.current.simState.status).toBe('TIMED_OUT');
    expect(result.current.simState.progress).toBeCloseTo(0.75);
    expect(result.current.simState.errorMessage).toBe('Busy');
  });
});

describe('streamSimulationProgress status listener', () => {
  class MockEventSource {
    static instances: MockEventSource[] = [];
    listeners = new Map<string, Array<(ev: MessageEvent) => void>>();
    closed = false;
    constructor(public url: string) {
      MockEventSource.instances.push(this);
    }
    addEventListener(type: string, cb: (ev: MessageEvent) => void) {
      const list = this.listeners.get(type) ?? [];
      list.push(cb);
      this.listeners.set(type, list);
    }
    emit(type: string, data: unknown) {
      const ev = { data: JSON.stringify(data) } as MessageEvent;
      for (const cb of this.listeners.get(type) ?? []) {
        cb(ev);
      }
    }
    close() {
      this.closed = true;
    }
  }

  let actualStream: typeof api.streamSimulationProgress;

  beforeEach(async () => {
    MockEventSource.instances = [];
    vi.stubGlobal('EventSource', MockEventSource);
    const actual = await vi.importActual<typeof import('../src/api/client')>('../src/api/client');
    actualStream = actual.streamSimulationProgress;
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it.each(['COMPLETED', 'TIMED_OUT'])('calls onComplete and closes on %s status event', (status) => {
    const onComplete = vi.fn();
    const onSimError = vi.fn();
    actualStream('sim-status-1', { onComplete, onSimError });

    const es = MockEventSource.instances[0]!;
    es.emit('status', { status });

    expect(es.closed).toBe(true);
    expect(onComplete).toHaveBeenCalledTimes(1);
    expect(onSimError).not.toHaveBeenCalled();
  });

  it('calls onSimError and closes on FAILED status event', () => {
    const onComplete = vi.fn();
    const onSimError = vi.fn();
    actualStream('sim-status-2', { onComplete, onSimError });

    const es = MockEventSource.instances[0]!;
    es.emit('status', { status: 'FAILED', errorMessage: 'Solver diverged' });

    expect(es.closed).toBe(true);
    expect(onSimError).toHaveBeenCalledWith('Solver diverged');
    expect(onComplete).not.toHaveBeenCalled();
  });
});
