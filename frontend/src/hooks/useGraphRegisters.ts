/**
 * Graph Register (Osci tab) state & persistence hook extracted from useEditor.
 * Handles creation, updates, deletion, signal assignment, and propagation of
 * component renames/deletions across registers.
 */
import { useCallback, type Dispatch, type MutableRefObject } from 'react';
import * as api from '../api/client';
import type { Action as EditorAction, EditorState } from '../model/store';
import type { GraphRegister } from '../model/types';
import { isGroundSignal } from '../simulation/chartData';
import { defaultGraphForSignal } from '../simulation/scopes';

/** Rewrites virtual probe/component signal names in graph registers after a component rename. */
export function propagateComponentRenameToGraphRegisters(
  regs: GraphRegister[],
  oldName: string,
  newName: string,
): { nextRegs: GraphRegister[]; changed: boolean } {
  let changed = false;
  const oldCurrent = `I(${oldName})`;
  const newCurrent = `I(${newName})`;
  const oldVolt = `V(${oldName})`;
  const newVolt = `V(${newName})`;

  const renameSig = (s: string) => {
    if (s === oldName) return newName;
    if (s === oldCurrent) return newCurrent;
    if (s === oldVolt) return newVolt;
    return s;
  };

  const nextRegs = regs.map((reg) => {
    const hasOld =
      reg.signals.some((s) => s === oldName || s === oldCurrent || s === oldVolt) ||
      (reg.signalGraphs &&
        (oldName in reg.signalGraphs || oldCurrent in reg.signalGraphs || oldVolt in reg.signalGraphs)) ||
      reg.hiddenSignals.some((s) => s === oldName || s === oldCurrent || s === oldVolt);
    if (!hasOld) return reg;
    changed = true;
    const nextSignals = Array.from(new Set(reg.signals.map(renameSig)));
    const nextSignalGraphs = { ...reg.signalGraphs };
    for (const [o, n] of [
      [oldName, newName],
      [oldCurrent, newCurrent],
      [oldVolt, newVolt],
    ] as const) {
      if (o in nextSignalGraphs) {
        nextSignalGraphs[n] = nextSignalGraphs[o];
        delete nextSignalGraphs[o];
      }
    }
    const nextHidden = Array.from(new Set(reg.hiddenSignals.map(renameSig)));
    return {
      ...reg,
      signals: nextSignals,
      signalGraphs: nextSignalGraphs,
      hiddenSignals: nextHidden,
    };
  });
  return { nextRegs, changed };
}

/** Removes signals belonging to deleted components from all graph registers. */
export function cleanGraphRegistersForDeletedComponents(
  regs: GraphRegister[],
  deletedNames: string[],
): { nextRegs: GraphRegister[]; changed: boolean } {
  const targetSet = new Set<string>();
  for (const n of deletedNames) {
    targetSet.add(n);
    targetSet.add(`I(${n})`);
    targetSet.add(`V(${n})`);
  }
  let changed = false;
  const nextRegs = regs.map((reg) => {
    const hasAny =
      reg.signals.some((s) => targetSet.has(s)) ||
      (reg.signalGraphs && Object.keys(reg.signalGraphs).some((s) => targetSet.has(s))) ||
      reg.hiddenSignals.some((s) => targetSet.has(s));
    if (!hasAny) return reg;
    changed = true;
    const nextSignals = reg.signals.filter((s) => !targetSet.has(s));
    const nextSignalGraphs = { ...reg.signalGraphs };
    for (const s of targetSet) {
      delete nextSignalGraphs[s];
    }
    const nextHidden = reg.hiddenSignals.filter((s) => !targetSet.has(s));
    return {
      ...reg,
      signals: nextSignals,
      signalGraphs: nextSignalGraphs,
      hiddenSignals: nextHidden,
    };
  });
  return { nextRegs, changed };
}

export function useGraphRegisters(params: {
  stateRef: MutableRefObject<EditorState>;
  versionRef: MutableRefObject<number>;
  dispatch: Dispatch<EditorAction>;
  setGraphRegsDirty: (dirty: boolean) => void;
  withLocalMutation?: <T>(fn: () => Promise<T>) => Promise<T>;
}) {
  const { stateRef, versionRef, dispatch, setGraphRegsDirty, withLocalMutation } = params;
  const runMutation = useCallback(
    <T,>(fn: () => Promise<T>): Promise<T> => (withLocalMutation ? withLocalMutation(fn) : fn()),
    [withLocalMutation],
  );

  const persistRegisters = useCallback(
    async (nextRegs: GraphRegister[]) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      try {
        const msg = await runMutation(() => api.setGraphRegisters(circuitId, nextRegs));
        if (msg?.modelVersion !== undefined) {
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
        }
      } catch (e) {
        console.warn('Failed to persist graph registers to backend:', e);
      }
    },
    [stateRef, versionRef, runMutation],
  );

  const setGraphRegisters = useCallback(
    async (registers: GraphRegister[]) => {
      dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: registers });
      setGraphRegsDirty(true);
      await persistRegisters(registers);
    },
    [dispatch, setGraphRegsDirty, persistRegisters],
  );

  const addGraphRegister = useCallback(
    async (initial?: Partial<GraphRegister>) => {
      const currentRegs = stateRef.current.graphRegisters || [];
      let idx = currentRegs.length + 1;
      while (
        currentRegs.some(
          (r) => r.name.toLowerCase() === `osci ${idx}` || r.id === `osci_${idx}`,
        )
      ) {
        idx++;
      }
      const newReg: GraphRegister = {
        id: `osci_${Date.now()}_${idx}`,
        name: `Osci ${idx}`,
        numGraphs: 1,
        signals: [],
        signalGraphs: {},
        hiddenSignals: [],
        yScaleMode: 'auto',
        cursorsEnabled: false,
        ...initial,
      };
      const nextRegs = [...currentRegs, newReg];
      dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: nextRegs });
      setGraphRegsDirty(true);
      await persistRegisters(nextRegs);
      return newReg;
    },
    [stateRef, dispatch, setGraphRegsDirty, persistRegisters],
  );

  const updateGraphRegister = useCallback(
    async (id: string, patch: Partial<GraphRegister>) => {
      const currentRegs = stateRef.current.graphRegisters || [];
      const nextRegs = currentRegs.map((reg) => (reg.id === id ? { ...reg, ...patch } : reg));
      dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: nextRegs });
      setGraphRegsDirty(true);
      await persistRegisters(nextRegs);
    },
    [stateRef, dispatch, setGraphRegsDirty, persistRegisters],
  );

  const addSignalToScope = useCallback(
    async (signalName: string, targetGraph?: number) => {
      const trimmed = signalName.trim();
      if (!trimmed || isGroundSignal(trimmed)) return;
      const regs = stateRef.current.graphRegisters || [];
      if (regs.length === 0) {
        const defaultG = (targetGraph || defaultGraphForSignal(trimmed, 'overlay')) as 1 | 2 | 3;
        const newReg: GraphRegister = {
          id: 'osci_1',
          name: 'Osci 1',
          numGraphs: 1,
          signals: [trimmed],
          signalGraphs: { [trimmed]: defaultG },
          hiddenSignals: [],
          yScaleMode: 'auto',
          cursorsEnabled: false,
        };
        dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: [newReg] });
        if (stateRef.current.circuitId) {
          const cid = stateRef.current.circuitId;
          try {
            const msg = await runMutation(() => api.setGraphRegisters(cid, [newReg]));
            if (msg?.modelVersion !== undefined) {
              versionRef.current = Math.max(versionRef.current, msg.modelVersion);
            }
          } catch {
            // ignore
          }
        }
        return;
      }

      const targetReg = regs[0];
      if (targetReg.signals.includes(trimmed)) return;
      const nextSignals = [...targetReg.signals, trimmed];
      const defaultG = (targetGraph ||
        defaultGraphForSignal(
          trimmed,
          targetReg.numGraphs === 2 ? '2-graphs' : targetReg.numGraphs === 3 ? '3-graphs' : 'overlay',
        )) as 1 | 2 | 3;
      const nextGraphs = {
        ...targetReg.signalGraphs,
        [trimmed]: defaultG,
      };
      await updateGraphRegister(targetReg.id, {
        signals: nextSignals,
        signalGraphs: nextGraphs,
      });
      dispatch({
        type: 'STATUS',
        status: `Added '${trimmed}' to Scope (Graph ${defaultG})`,
      });
    },
    [stateRef, dispatch, updateGraphRegister],
  );

  const removeSignalFromScope = useCallback(
    async (signalName: string) => {
      const trimmed = signalName.trim();
      const regs = stateRef.current.graphRegisters || [];
      if (regs.length === 0) return;
      const targetReg = regs[0];
      if (!targetReg.signals.includes(trimmed)) return;
      const nextSignals = targetReg.signals.filter((s) => s !== trimmed);
      const nextGraphs = { ...targetReg.signalGraphs };
      delete nextGraphs[trimmed];
      await updateGraphRegister(targetReg.id, {
        signals: nextSignals,
        signalGraphs: nextGraphs,
      });
      dispatch({
        type: 'STATUS',
        status: `Removed '${trimmed}' from Scope`,
      });
    },
    [stateRef, dispatch, updateGraphRegister],
  );

  const removeGraphRegister = useCallback(
    async (id: string) => {
      const currentRegs = stateRef.current.graphRegisters || [];
      let nextRegs = currentRegs.filter((reg) => reg.id !== id);
      if (nextRegs.length === 0) {
        nextRegs = [
          {
            id: 'osci_1',
            name: 'Osci 1',
            numGraphs: 1,
            signals: [],
            signalGraphs: {},
            hiddenSignals: [],
            yScaleMode: 'auto',
            cursorsEnabled: false,
          },
        ];
      }
      dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: nextRegs });
      setGraphRegsDirty(true);
      await persistRegisters(nextRegs);
    },
    [stateRef, dispatch, setGraphRegsDirty, persistRegisters],
  );

  return {
    setGraphRegisters,
    addGraphRegister,
    updateGraphRegister,
    addSignalToScope,
    removeSignalFromScope,
    removeGraphRegister,
  };
}
