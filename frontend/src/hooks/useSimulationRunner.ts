/**
 * Simulation lifecycle & script debugger hook extracted from useEditor.
 * Manages SSE progress streaming, REST polling fallback, run/pause/resume/cancel,
 * breakpoint toggling, and run settings persistence.
 */
import { useCallback, useEffect, useRef, useState, type Dispatch, type MutableRefObject } from 'react';
import * as api from '../api/client';
import type { Action as EditorAction, EditorState } from '../model/store';
import type {
  SimRunSettings,
  SimulationDefaults,
  SimulationResponse,
  SimulationStatus,
} from '../model/types';
import { extractAvailableSignals, formatEngineeringValue } from '../model/componentSchema';
import { SIMULATION_DEFAULTS } from '../model/constants';
import { isGroundSignal } from '../simulation/chartData';

/**
 * Surfaces any engine warnings after simulation completion via status bar.
 */
function announceCompletionWarnings(
  warnings: string[] | undefined,
  dispatch: Dispatch<EditorAction>,
) {
  const count = warnings?.length ?? 0;
  if (count > 0) {
    dispatch({
      type: 'STATUS',
      status: `⚠️ Simulation completed with ${count} warning${count > 1 ? 's' : ''} — see the Simulation panel for details`,
    });
  }
}

export function useSimulationRunner(params: {
  stateRef: MutableRefObject<EditorState>;
  dispatch: Dispatch<EditorAction>;
}) {
  const { stateRef, dispatch } = params;

  const [simStatus, setSimStatus] = useState<SimulationStatus | null>(null);
  const [simProgress, setSimProgress] = useState(0);
  const [simResults, setSimResults] = useState<Record<string, number[]> | null>(null);
  const [simError, setSimError] = useState<string | null>(null);
  const [simWarnings, setSimWarnings] = useState<string[]>([]);
  const [simCanContinue, setSimCanContinue] = useState(false);
  const [simSimulatedTime, setSimSimulatedTime] = useState<number | null>(null);
  const [simTargetTime, setSimTargetTime] = useState<number | null>(null);
  const [simDefaults, setSimDefaults] = useState<SimulationDefaults | null>(null);
  const [scriptBreakpoints, setScriptBreakpointsState] = useState<Record<string, number[]>>({});
  const [debugPause, setDebugPause] = useState<api.ScriptDebugSnapshot | null>(null);
  const [debugState, setDebugState] = useState<api.ScriptDebugState | null>(null);
  const [simSettings, setSimSettings] = useState<SimRunSettings | null>(null);

  const simPollTimerRef = useRef<number | null>(null);
  const simStreamStopRef = useRef<(() => void) | null>(null);
  const currentSimIdRef = useRef<string | null>(null);
  const simDefaultsRef = useRef<SimulationDefaults | null>(null);
  simDefaultsRef.current = simDefaults;
  const scriptBreakpointsRef = useRef(scriptBreakpoints);
  scriptBreakpointsRef.current = scriptBreakpoints;
  const simStatusRef = useRef(simStatus);
  simStatusRef.current = simStatus;
  const simProgressRef = useRef(simProgress);
  simProgressRef.current = simProgress;

  const stopPolling = useCallback(() => {
    if (simPollTimerRef.current !== null) {
      clearInterval(simPollTimerRef.current);
      simPollTimerRef.current = null;
    }
  }, []);

  const stopStream = useCallback(() => {
    simStreamStopRef.current?.();
    simStreamStopRef.current = null;
  }, []);

  /** Clears simulation UI state and stops live updates when switching circuits. */
  const resetSimulationState = useCallback(() => {
    stopPolling();
    stopStream();
    if (currentSimIdRef.current) {
      const status = simStatusRef.current;
      if (status === 'PENDING' || status === 'RUNNING' || status === 'PAUSED') {
        void api.cancelSimulation(currentSimIdRef.current).catch(() => { /* ALLOWED: best-effort cancel during cleanup */ });
      }
      currentSimIdRef.current = null;
    }
    setSimStatus(null);
    setSimProgress(0);
    setSimResults(null);
    setSimError(null);
    setSimWarnings([]);
    setSimCanContinue(false);
    setSimSimulatedTime(null);
    setSimTargetTime(null);
    setDebugPause(null);
    setDebugState(null);
    setScriptBreakpointsState({});
    scriptBreakpointsRef.current = {};
    setSimSettings(null);
  }, [stopPolling, stopStream]);

  // Cleanup polling timer and SSE stream on unmount
  useEffect(() => {
    return () => {
      if (simPollTimerRef.current !== null) {
        clearInterval(simPollTimerRef.current);
      }
      simStreamStopRef.current?.();
    };
  }, []);

  /** Shared handler for COMPLETED and TIMED_OUT simulation responses. */
  const applyFinishedResponse = useCallback(
    async (simId: string, current: SimulationResponse) => {
      let results: Record<string, number[]>;
      if (current.results) {
        results = current.results;
      } else {
        try {
          const binary = await api.getSimulationResultsBinary(simId, { precision: 'f64' });
          results = {};
          for (const signal of binary.signals) {
            const col = binary.data[signal];
            if (col) {
              results[signal] = Array.from(col);
            }
          }
        } catch (err) {
          if (err instanceof api.ApiError && (err.status === 404 || err.status === 405 || err.status === 501)) {
            results = await api.getSimulationResults(simId);
          } else {
            throw err;
          }
        }
      }
      setSimResults(results);
      setSimWarnings(current.warnings || []);
      setSimCanContinue(current.canContinue === true);
      const reachedTime =
        typeof current.simulatedTime === 'number' && Number.isFinite(current.simulatedTime)
          ? current.simulatedTime
          : current.progressDetails?.currentTime ?? null;
      const targetTimeVal =
        typeof current.targetTime === 'number' && Number.isFinite(current.targetTime)
          ? current.targetTime
          : current.progressDetails?.endTime ?? null;
      setSimSimulatedTime(reachedTime);
      setSimTargetTime(targetTimeVal);
      setSimError(null);

      if (current.status === 'COMPLETED') {
        setSimProgress(1.0);
        announceCompletionWarnings(current.warnings, dispatch);
      } else {
        const frac =
          reachedTime !== null && targetTimeVal !== null && targetTimeVal > 0
            ? Math.min(0.99, Math.max(0, reachedTime / targetTimeVal))
            : current.progress !== undefined
              ? Math.min(0.99, Math.max(0, current.progress))
              : 0.5;
        setSimProgress(frac);
        const reachedLabel = reachedTime !== null ? formatEngineeringValue(reachedTime, 's') : 'partial time';
        dispatch({
          type: 'STATUS',
          status: `Simulation timed out at ${reachedLabel} — click Resume or +Continue to go on`,
        });
      }
    },
    [dispatch],
  );

  /** REST polling fallback for when the SSE stream cannot be established. */
  const startPolling = useCallback(
    (simId: string) => {
      stopPolling();
      const pollInterval = window.setInterval(async () => {
        if (currentSimIdRef.current !== simId) {
          clearInterval(pollInterval);
          return;
        }
        try {
          const current = await api.getSimulation(simId, { includeResults: false });
          setSimStatus(current.status);
          if (current.progressDetails) {
            const { currentStep, totalSteps } = current.progressDetails;
            if (totalSteps > 0) {
              setSimProgress(currentStep / totalSteps);
            }
          }
          if (current.status === 'COMPLETED' || current.status === 'TIMED_OUT') {
            clearInterval(pollInterval);
            simPollTimerRef.current = null;
            await applyFinishedResponse(simId, current);
          } else if (current.status === 'FAILED' || current.status === 'CANCELLED') {
            clearInterval(pollInterval);
            simPollTimerRef.current = null;
            setSimCanContinue(false);
            const errMsg = current.errorMessage || 'Simulation failed or was cancelled';
            setSimError(errMsg);
            setSimWarnings(current.warnings || []);
            dispatch({ type: 'STATUS', status: `Simulation failed: ${errMsg}` });
          }
        } catch (err) {
          clearInterval(pollInterval);
          simPollTimerRef.current = null;
          setSimStatus('FAILED');
          setSimCanContinue(false);
          const errMsg = (err as Error).message;
          setSimError(errMsg);
          dispatch({ type: 'STATUS', status: `Simulation failed: ${errMsg}` });
        }
      }, SIMULATION_DEFAULTS.POLL_INTERVAL_MS);
      simPollTimerRef.current = pollInterval;
    },
    [applyFinishedResponse, stopPolling, dispatch],
  );

  const finalizeSimulation = useCallback(
    async (simId: string) => {
      stopStream();
      setDebugPause(null);
      setDebugState(null);
      try {
        const current = await api.getSimulation(simId, { includeResults: false });
        setSimStatus(current.status);
        if (current.status === 'COMPLETED' || current.status === 'TIMED_OUT') {
          await applyFinishedResponse(simId, current);
        } else if (current.status === 'FAILED' || current.status === 'CANCELLED') {
          setSimCanContinue(false);
          const errMsg = current.errorMessage || 'Simulation failed or was cancelled';
          setSimError(errMsg);
          setSimWarnings(current.warnings || []);
          dispatch({ type: 'STATUS', status: `Simulation failed: ${errMsg}` });
        } else {
          startPolling(simId);
        }
      } catch (err) {
        setSimStatus('FAILED');
        setSimCanContinue(false);
        const errMsg = (err as Error).message;
        setSimError(errMsg);
        dispatch({ type: 'STATUS', status: `Simulation failed: ${errMsg}` });
      }
    },
    [applyFinishedResponse, startPolling, stopStream, dispatch],
  );

  const runSimulation = useCallback(
    async (config?: {
      simulationTime?: number;
      timeStep?: number;
      solverType?: string;
      backend?: string;
      signals?: string[];
      maxPoints?: number;
      recordStartTime?: number;
      timeoutSeconds?: number;
    }) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;

      const simTime = config?.simulationTime ?? simDefaultsRef.current?.duration ?? 0.02;
      const tStep = config?.timeStep ?? simDefaultsRef.current?.timeStep ?? 1e-6;
      const solver = config?.solverType ?? simDefaultsRef.current?.solverType ?? 'backward-euler';

      const activeSignals = new Set<string>();
      if (config?.signals && config.signals.length > 0) {
        config.signals.forEach((s) => s && s.trim() && !isGroundSignal(s.trim()) && activeSignals.add(s.trim()));
      } else if (simDefaultsRef.current?.signals) {
        simDefaultsRef.current.signals.forEach((s) => s && s.trim() && !isGroundSignal(s.trim()) && activeSignals.add(s.trim()));
      }

      const availableSigs = extractAvailableSignals(stateRef.current.components, stateRef.current.wires);
      for (const sig of availableSigs) {
        if (sig && sig.trim() && !isGroundSignal(sig.trim())) {
          const s = sig.trim();
          if (s.startsWith('Ploss_') || s.startsWith('Tj_') || s.startsWith('Phi_')) {
            continue;
          }
          activeSignals.add(s);
        }
      }

      for (const reg of stateRef.current.graphRegisters || []) {
        if (reg.signals) {
          for (const s of reg.signals) {
            if (s && s.trim() && !isGroundSignal(s.trim())) {
              activeSignals.add(s.trim());
            }
          }
        }
      }

      const signalsToSimulate = activeSignals.size > 0 ? Array.from(activeSignals) : undefined;

      stopPolling();
      stopStream();

      setSimStatus('RUNNING');
      setSimProgress(0.05);
      setSimError(null);
      setSimWarnings([]);
      setSimCanContinue(false);
      setSimSimulatedTime(null);
      setSimTargetTime(null);
      setDebugPause(null);
      setDebugState(null);

      try {
        const sim = await api.submitSimulation({
          circuitId,
          simulationTime: simTime,
          timeStep: tStep,
          solverType: solver,
          backend: config?.backend,
          signals: signalsToSimulate,
          maxPoints: config?.maxPoints,
          recordStartTime: config?.recordStartTime,
          timeoutSeconds: config?.timeoutSeconds,
          breakpoints:
            Object.keys(scriptBreakpointsRef.current).length > 0
              ? scriptBreakpointsRef.current
              : undefined,
        });
        currentSimIdRef.current = sim.simulationId;

        simStreamStopRef.current = api.streamSimulationProgress(sim.simulationId, {
          onProgress: (progress) => setSimProgress(Math.max(0.05, progress)),
          onComplete: () => void finalizeSimulation(sim.simulationId),
          onSimError: () => void finalizeSimulation(sim.simulationId),
          onConnectionError: () => startPolling(sim.simulationId),
          onDebugPaused: (snapshot) => setDebugPause(snapshot),
        });
      } catch (err) {
        setSimStatus('FAILED');
        const msg = (err as Error).message;
        setSimError(msg);
        dispatch({ type: 'STATUS', status: `Simulation failed: ${msg}` });
      }
    },
    [stateRef, dispatch, finalizeSimulation, startPolling, stopPolling, stopStream],
  );

  const cancelSimulation = useCallback(async () => {
    stopPolling();
    stopStream();
    const simId = currentSimIdRef.current;
    if (simId) {
      try {
        await api.cancelSimulation(simId);
      } catch {
        // ignore
      }
    }
    setSimStatus('CANCELLED');
  }, [stopPolling, stopStream]);

  const pauseSimulation = useCallback(async () => {
    const simId = currentSimIdRef.current;
    if (!simId) return;
    try {
      const response = await api.pauseSimulation(simId);
      setSimStatus(response.status);
    } catch (err) {
      setSimError((err as Error).message);
    }
  }, []);

  const resumeSimulation = useCallback(async () => {
    const simId = currentSimIdRef.current;
    if (!simId) return;
    try {
      const response = await api.resumeSimulation(simId);
      setSimStatus(response.status);
    } catch (err) {
      setSimError((err as Error).message);
    }
  }, []);

  /**
   * Continues a completed or timed-out simulation using its retained state.
   * Omit additionalTime when TIMED_OUT to resume the remaining time to targetTime.
   */
  const continueSimulation = useCallback(
    async (additionalTime?: number, timeoutSeconds?: number) => {
      const simId = currentSimIdRef.current;
      if (!simId) return;
      const prevStatus = simStatusRef.current;
      if (prevStatus !== 'COMPLETED' && prevStatus !== 'TIMED_OUT') return;
      if (additionalTime === undefined) {
        if (prevStatus !== 'TIMED_OUT') return;
      } else if (!Number.isFinite(additionalTime) || additionalTime <= 0) {
        return;
      }

      const prevProgress = simProgressRef.current;
      stopPolling();
      stopStream();
      setSimStatus('RUNNING');
      setSimProgress(0.05);
      setSimError(null);
      setDebugPause(null);

      try {
        const bps = Object.keys(scriptBreakpointsRef.current).length > 0
          ? scriptBreakpointsRef.current
          : undefined;
        await api.continueSimulation(simId, additionalTime, timeoutSeconds, bps);
        simStreamStopRef.current = api.streamSimulationProgress(simId, {
          onProgress: (progress) => setSimProgress(Math.max(0.05, progress)),
          onComplete: () => void finalizeSimulation(simId),
          onSimError: () => void finalizeSimulation(simId),
          onConnectionError: () => startPolling(simId),
          onDebugPaused: (snapshot) => setDebugPause(snapshot),
        });
      } catch (err) {
        const msg = (err as Error).message;
        let restored: SimulationStatus = prevStatus ?? 'COMPLETED';
        let restoredReached: number | null = null;
        let restoredTarget: number | null = null;
        try {
          const current = await api.getSimulation(simId, { includeResults: false });
          restored = current.status;
          if (current.canContinue !== undefined) {
            setSimCanContinue(current.canContinue);
          }
          if (current.simulatedTime !== undefined) {
            setSimSimulatedTime(current.simulatedTime);
            restoredReached =
              typeof current.simulatedTime === 'number' && Number.isFinite(current.simulatedTime)
                ? current.simulatedTime
                : null;
          }
          if (current.targetTime !== undefined) {
            setSimTargetTime(current.targetTime);
            restoredTarget =
              typeof current.targetTime === 'number' && Number.isFinite(current.targetTime)
                ? current.targetTime
                : null;
          }
        } catch {
          // keep fallback status when server lookup fails
        }
        setSimStatus(restored);
        if (restored === 'RUNNING' || restored === 'PENDING') {
          simStreamStopRef.current = api.streamSimulationProgress(simId, {
            onProgress: (progress) => setSimProgress(Math.max(0.05, progress)),
            onComplete: () => void finalizeSimulation(simId),
            onSimError: () => void finalizeSimulation(simId),
            onConnectionError: () => startPolling(simId),
            onDebugPaused: (snapshot) => setDebugPause(snapshot),
          });
          dispatch({
            type: 'STATUS',
            status: 'Continuation is running on server — tracking resumed',
          });
        } else if (restored === 'PAUSED') {
          startPolling(simId);
          dispatch({
            type: 'STATUS',
            status: 'Continuation is paused on server — monitoring resumed',
          });
        } else if (restored === 'COMPLETED') {
          setSimProgress(1.0);
          setSimError(msg);
          dispatch({ type: 'STATUS', status: `Continue failed: ${msg}` });
        } else if (restored === 'TIMED_OUT') {
          const frac =
            restoredReached !== null && restoredTarget !== null && restoredTarget > 0
              ? Math.min(0.99, Math.max(0, restoredReached / restoredTarget))
              : prevProgress;
          setSimProgress(frac);
          setSimError(msg);
          dispatch({ type: 'STATUS', status: `Continue failed: ${msg}` });
        } else {
          setSimError(msg);
          dispatch({ type: 'STATUS', status: `Continue failed: ${msg}` });
        }
      }
    },
    [dispatch, finalizeSimulation, startPolling, stopPolling, stopStream],
  );

  /** Toggles a breakpoint line of a script block; live-updates a running sim. */
  const toggleScriptBreakpoint = useCallback((blockName: string, line: number) => {
    const current = scriptBreakpointsRef.current[blockName] ?? [];
    const next = current.includes(line)
      ? current.filter((l) => l !== line)
      : [...current, line].sort((a, b) => a - b);
    const updated = { ...scriptBreakpointsRef.current };
    if (next.length > 0) {
      updated[blockName] = next;
    } else {
      delete updated[blockName];
    }
    scriptBreakpointsRef.current = updated;
    setScriptBreakpointsState(updated);

    const simId = currentSimIdRef.current;
    const status = simStatusRef.current;
    if (simId && (status === 'RUNNING' || status === 'PAUSED')) {
      void api.setScriptBreakpoints(simId, updated).catch(() => { /* ALLOWED: best-effort breakpoint sync */ });
    }
  }, []);

  /** Steps one statement of the script block paused at a breakpoint. */
  const debugStep = useCallback(async () => {
    const simId = currentSimIdRef.current;
    if (!simId) return;
    setDebugPause(null);
    try {
      await api.debugStep(simId);
    } catch (err) {
      setSimError((err as Error).message);
    }
  }, []);

  /** Continues the script paused at a breakpoint until the next one. */
  const debugResume = useCallback(async () => {
    const simId = currentSimIdRef.current;
    if (!simId) return;
    setDebugPause(null);
    try {
      await api.debugResume(simId);
    } catch (err) {
      setSimError((err as Error).message);
    }
  }, []);

  /** Stores user-edited simulation run settings (duration, dt, solver). */
  const updateSimSettings = useCallback((settings: SimRunSettings) => {
    setSimSettings(settings);
  }, []);

  // Poll the script debug state while a run is active
  useEffect(() => {
    if (simStatus !== 'RUNNING' && simStatus !== 'PAUSED') {
      setDebugState(null);
      return;
    }
    const simId = currentSimIdRef.current;
    if (!simId) {
      return;
    }
    let cancelled = false;
    const poll = async () => {
      try {
        const next = await api.getScriptDebugState(simId);
        if (!cancelled) {
          setDebugState(next);
        }
      } catch (err) {
        console.debug('Script debug state poll ended:', err);
      }
    };
    void poll();
    const timer = window.setInterval(() => void poll(), 800);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [simStatus]);

  return {
    simState: {
      status: simStatus,
      progress: simProgress,
      results: simResults,
      errorMessage: simError,
      warnings: simWarnings,
      canContinue: simCanContinue,
      simulatedTime: simSimulatedTime,
      targetTime: simTargetTime,
      defaults: simDefaults,
      simSettings,
      scriptBreakpoints,
      debugPause,
      debugState,
    },
    setSimDefaults,
    setSimWarnings,
    resetSimulationState,
    runSimulation,
    cancelSimulation,
    pauseSimulation,
    resumeSimulation,
    continueSimulation,
    toggleScriptBreakpoint,
    debugStep,
    debugResume,
    updateSimSettings,
  };
}
