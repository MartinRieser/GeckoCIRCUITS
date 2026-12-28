/**
 * Editor controller: owns the reducer state, exposes action creators that
 * perform REST calls and feed results back into the store, manages simulation
 * execution and polling, and keeps the WebSocket subscription alive.
 */
import { useCallback, useEffect, useReducer, useRef, useState } from 'react';
import * as api from '../api/client';
import { initialState, editorReducer } from '../model/store';
import type {
  CatalogEntry,
  ChangeMessage,
  ComponentPayload,
  ComponentPatch,
  WirePayload,
} from '../model/types';
import {
  nextOrientation,
  terminalPositions,
  findPlacementConflict,
  normalizeLegacyMultiPinWires,
  planChannelRemovalWireEdits,
  planTerminalCountWireEdits,
} from '../model/geometry';
import {
  CTRL_TYPE,
  isVoltmeterComponent,
  isAmmeterComponent,
  getCoupledComponentName,
  getComponentMeta,
} from '../model/componentSchema';
import { isScopeComponent, isScriptComponent } from '../simulation/scopes';
import { BLANK_CIRCUIT_IPES } from '../model/blankCircuit';
import { SENTINEL_UNSET } from '../model/constants';
import { flipRoute, densePoints, routeWireWithAnchors, deconflictMovedWires } from '../canvas/WireRouter';
import { addRecentFile, type RecentFileEntry } from '../model/recentFiles';
import {
  isDesktop,
  hasNativeFileSystemAccess,
  hasActiveFileTarget,
  clearActiveFileHandle,
  isNativeLibraryDiskPath,
  resolveNativeLibraryPath,
  readIpesFileNative,
  saveFileNative,
  saveFileDirectNative,
  type OpenFilePayload,
} from '../desktop';
import {
  cleanGraphRegistersForDeletedComponents,
  propagateComponentRenameToGraphRegisters,
  useGraphRegisters,
} from './useGraphRegisters';
import { useSimulationRunner } from './useSimulationRunner';
import { useAgentActivity } from './useAgentActivity';

export function useEditor() {
  const [state, dispatch] = useReducer(editorReducer, initialState);
  const [catalog, setCatalog] = useState<CatalogEntry[]>([]);
  const [wsConnected, setWsConnected] = useState(false);
  const [savedVersion, setSavedVersion] = useState(0);
  const [graphRegsDirty, setGraphRegsDirty] = useState(false);
  const [scriptCompileErrors, setScriptCompileErrors] = useState<Record<string, string>>({});
  const versionRef = useRef(0);
  const pendingLocalMutationsRef = useRef(0);
  const localMutationVersionsRef = useRef<Set<number>>(new Set());
  const bufferedWsChangesRef = useRef<ChangeMessage[]>([]);
  const activeCircuitIdRef = useRef<string | null>(null);
  const refreshRef = useRef<(circuitId: string) => Promise<unknown>>(() => Promise.resolve(null));
  const recordExternalChangeRef = useRef<(msg: ChangeMessage) => void>(() => {});
  const unsubscribeRef = useRef<(() => void) | null>(null);
  const agentActivity = useAgentActivity();

  const recordLocalVersion = useCallback((version: number | undefined) => {
    if (typeof version !== 'number' || !Number.isFinite(version)) return;
    localMutationVersionsRef.current.add(version);
    versionRef.current = Math.max(versionRef.current, version);
    if (localMutationVersionsRef.current.size > 64) {
      const cutoff = versionRef.current - 32;
      for (const v of localMutationVersionsRef.current) {
        if (v < cutoff) localMutationVersionsRef.current.delete(v);
      }
    }
  }, []);

  const withLocalMutation = useCallback(async <T,>(fn: () => Promise<T>): Promise<T> => {
    pendingLocalMutationsRef.current += 1;
    try {
      const res = await fn();
      if (
        res &&
        typeof res === 'object' &&
        'modelVersion' in res &&
        typeof (res as { modelVersion?: unknown }).modelVersion === 'number'
      ) {
        recordLocalVersion((res as { modelVersion: number }).modelVersion);
      }
      return res;
    } finally {
      pendingLocalMutationsRef.current = Math.max(0, pendingLocalMutationsRef.current - 1);
      if (pendingLocalMutationsRef.current === 0 && bufferedWsChangesRef.current.length > 0) {
        const cid = activeCircuitIdRef.current;
        const queued = bufferedWsChangesRef.current;
        bufferedWsChangesRef.current = [];
        const externalMsgs: ChangeMessage[] = [];
        for (const msg of queued) {
          if (cid && msg.circuitId && msg.circuitId !== cid) continue;
          if (localMutationVersionsRef.current.has(msg.modelVersion)) {
            localMutationVersionsRef.current.delete(msg.modelVersion);
            continue;
          }
          externalMsgs.push(msg);
        }
        if (externalMsgs.length > 0 && cid) {
          for (const ext of externalMsgs) {
            recordExternalChangeRef.current(ext);
          }
          void refreshRef.current(cid);
        }
      }
    }
  }, [recordLocalVersion]);

  // latest state for callbacks that need current values without re-creating
  const stateRef = useRef(state);
  stateRef.current = state;

  const {
    simState,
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
  } = useSimulationRunner({ stateRef, dispatch });

  const {
    setGraphRegisters,
    addGraphRegister,
    updateGraphRegister,
    addSignalToScope,
    removeSignalFromScope,
    removeGraphRegister,
  } = useGraphRegisters({
    stateRef,
    versionRef,
    dispatch,
    setGraphRegsDirty,
    withLocalMutation,
  });

  useEffect(() => {
    api
      .getCatalog()
      .then((c) => setCatalog(c.types))
      .catch(() => setCatalog([]));
  }, []);

  const refresh = useCallback(async (circuitId: string) => {
    try {
      const snapshot = await api.getEditorModel(circuitId);
      versionRef.current = snapshot.modelVersion;
      setSimDefaults(snapshot.simulationDefaults ?? null);
      setScriptCompileErrors((prev) => {
        const liveNames = new Set(snapshot.components.map((c) => c.name));
        let changed = false;
        const next: Record<string, string> = {};
        for (const [k, v] of Object.entries(prev)) {
          if (liveNames.has(k)) {
            next[k] = v;
          } else {
            changed = true;
          }
        }
        return changed ? next : prev;
      });
      dispatch({ type: 'SNAPSHOT', snapshot });

      // One-time legacy migration: circuits stored with the old CENTERED
      // multi-pin layout get their scope/script wire endpoints re-bound to
      // the anchored pins (same channel index), then persisted back so the
      // file converges to the current layout. Idempotent — already-migrated
      // endpoints sit on anchored pins and match no legacy pin.
      const legacyEdits = normalizeLegacyMultiPinWires(snapshot.components, snapshot.wires ?? []);
      if (legacyEdits.length > 0) {
        await Promise.all(
          legacyEdits.map(async (edit) => {
            try {
              const wireMsg = await withLocalMutation(() =>
                api.patchConnection(circuitId, edit.index, { points: edit.points }),
              );
              const payload = wireMsg.payload as WirePayload;
              dispatch({
                type: 'WIRE_PATCHED',
                index: edit.index,
                points: payload.points,
                label: payload.label,
                version: wireMsg.modelVersion,
              });
              versionRef.current = Math.max(versionRef.current, wireMsg.modelVersion);
            } catch {
              // ignore failure to patch legacy wire
            }
          }),
        );
        dispatch({
          type: 'STATUS',
          status: `Migrated ${legacyEdits.length} wire${legacyEdits.length === 1 ? '' : 's'} to the new anchored multi-pin layout`,
        });
      }
      return snapshot;
    } catch (e) {
      dispatch({ type: 'STATUS', status: `Refresh failed: ${(e as Error).message}` });
      return null;
    }
  }, []);

  const reportError = useCallback((e: unknown) => {
    dispatch({ type: 'STATUS', status: `Error: ${(e as Error).message}` });
  }, []);

  const { recordExternalChange, clearLog } = agentActivity;
  refreshRef.current = refresh;
  recordExternalChangeRef.current = recordExternalChange;

  const attachSubscription = useCallback(
    (circuitId: string) => {
      unsubscribeRef.current?.();
      activeCircuitIdRef.current = circuitId;
      bufferedWsChangesRef.current = [];
      localMutationVersionsRef.current.clear();
      setScriptCompileErrors({});
      unsubscribeRef.current = api.subscribeCircuitChanges(
        circuitId,
        (msg) => {
          if (localMutationVersionsRef.current.has(msg.modelVersion)) {
            localMutationVersionsRef.current.delete(msg.modelVersion);
            return;
          }
          if (pendingLocalMutationsRef.current > 0) {
            bufferedWsChangesRef.current.push(msg);
            return;
          }
          if (msg.modelVersion <= versionRef.current) return;
          if (msg.operation === 'undo' || msg.operation === 'redo') {
            setScriptCompileErrors({});
          } else if (msg.operation === 'patchComponent' && msg.payload && typeof msg.payload === 'object') {
            const p = msg.payload as Partial<ComponentPayload>;
            const name = p.name;
            if (name) {
              setScriptCompileErrors((prev) => {
                if (msg.compileError) {
                  return { ...prev, [name]: msg.compileError };
                }
                if (name in prev) {
                  const next = { ...prev };
                  delete next[name];
                  return next;
                }
                return prev;
              });
            }
          }
          recordExternalChange(msg);
          refresh(circuitId);
        },
        setWsConnected,
      );
    },
    [refresh, recordExternalChange],
  );

  const open = useCallback(
    async (file: File) => {
      resetSimulationState();
      clearLog();
      bufferedWsChangesRef.current = [];
      localMutationVersionsRef.current.clear();
      clearActiveFileHandle();
      if (stateRef.current.circuitId) {
        api.deleteCircuit(stateRef.current.circuitId).catch(() => { /* ALLOWED: fire-and-forget cleanup of previous circuit */ });
      }
      dispatch({ type: 'STATUS', status: `Loading ${file.name}...` });
      try {
        const base64 = await api.fileToBase64(file);
        const nativePath = (file as File & { path?: string }).path ?? null;
        const circuitId = await api.uploadIpesBase64(base64, file.name, nativePath);
        attachSubscription(circuitId);
        const snapshot = await refresh(circuitId);
        dispatch({ type: 'SET_FILENAME', filename: file.name, filePath: nativePath });
        setSavedVersion(versionRef.current);
        setGraphRegsDirty(false);
        addRecentFile(file.name, base64, snapshot?.components.length ?? stateRef.current.components.length, nativePath);
        dispatch({ type: 'STATUS', status: `Loaded ${file.name}` });
      } catch (e) {
        reportError(e);
      }
    },
    [attachSubscription, clearLog, refresh, reportError, resetSimulationState],
  );

  const openContent = useCallback(
    async (content: string, filename = 'circuit.ipes') => {
      resetSimulationState();
      clearLog();
      bufferedWsChangesRef.current = [];
      localMutationVersionsRef.current.clear();
      clearActiveFileHandle();
      if (stateRef.current.circuitId) {
        api.deleteCircuit(stateRef.current.circuitId).catch(() => { /* ALLOWED: fire-and-forget cleanup of previous circuit */ });
      }
      dispatch({ type: 'STATUS', status: `Loading ${filename}...` });
      try {
        const circuitId = await api.uploadIpesString(content, filename);
        attachSubscription(circuitId);
        const snapshot = await refresh(circuitId);
        dispatch({ type: 'SET_FILENAME', filename, filePath: null });
        setSavedVersion(versionRef.current);
        setGraphRegsDirty(false);
        addRecentFile(filename, content, snapshot?.components.length ?? stateRef.current.components.length, null);
        dispatch({ type: 'STATUS', status: `Loaded ${filename}` });
      } catch (e) {
        reportError(e);
      }
    },
    [attachSubscription, clearLog, refresh, reportError, resetSimulationState],
  );

  const newCircuit = useCallback(async () => {
    await openContent(BLANK_CIRCUIT_IPES, 'Untitled.ipes');
  }, [openContent]);

  /** Opens a circuit the desktop shell handed over (base64 of gzip or plain). */
  const openBase64 = useCallback(
    async (base64: string, filename = 'circuit.ipes', path: string | null = null) => {
      resetSimulationState();
      clearLog();
      bufferedWsChangesRef.current = [];
      localMutationVersionsRef.current.clear();
      if (stateRef.current.circuitId) {
        api.deleteCircuit(stateRef.current.circuitId).catch(() => { /* ALLOWED: fire-and-forget cleanup of previous circuit */ });
      }
      dispatch({ type: 'STATUS', status: `Loading ${filename}...` });
      try {
        const circuitId = await api.uploadIpesBase64(base64, filename, path);
        attachSubscription(circuitId);
        const snapshot = await refresh(circuitId);
        dispatch({ type: 'SET_FILENAME', filename, filePath: path });
        setSavedVersion(versionRef.current);
        setGraphRegsDirty(false);
        addRecentFile(filename, base64, snapshot?.components.length ?? stateRef.current.components.length, path);
        dispatch({ type: 'STATUS', status: `Loaded ${filename}` });
      } catch (e) {
        reportError(e);
      }
    },
    [attachSubscription, clearLog, refresh, reportError, resetSimulationState],
  );

  /** Opens a circuit from the Recent Files list. */
  const openRecent = useCallback(
    async (entry: RecentFileEntry) => {
      resetSimulationState();
      clearLog();
      bufferedWsChangesRef.current = [];
      localMutationVersionsRef.current.clear();
      if (stateRef.current.circuitId) {
        api.deleteCircuit(stateRef.current.circuitId).catch(() => { /* ALLOWED: fire-and-forget cleanup of previous circuit */ });
      }
      dispatch({ type: 'STATUS', status: `Loading ${entry.name}...` });
      try {
        const diskPayload = await readIpesFileNative(entry.filePath, entry.name);
        if (diskPayload) {
          await openBase64(
            diskPayload.base64,
            diskPayload.name || entry.name,
            diskPayload.path ?? entry.filePath ?? null,
          );
          return;
        }

        clearActiveFileHandle();
        let circuitId: string;
        if (entry.content.startsWith('GECKO') || entry.content.includes('\n')) {
          circuitId = await api.uploadIpesString(entry.content, entry.name, entry.filePath ?? null);
        } else {
          circuitId = await api.uploadIpesBase64(entry.content, entry.name, entry.filePath ?? null);
        }
        attachSubscription(circuitId);
        const snapshot = await refresh(circuitId);
        dispatch({ type: 'SET_FILENAME', filename: entry.name, filePath: entry.filePath ?? null });
        setSavedVersion(versionRef.current);
        setGraphRegsDirty(false);
        addRecentFile(
          entry.name,
          entry.content,
          snapshot?.components.length ?? stateRef.current.components.length,
          entry.filePath ?? null,
        );
        dispatch({ type: 'STATUS', status: `Loaded ${entry.name}` });
      } catch (e) {
        reportError(e);
      }
    },
    [attachSubscription, clearLog, openBase64, refresh, reportError, resetSimulationState],
  );

  // Shared in-flight promise so the auto-init effect and a concurrent arm()
  // create the blank workspace only once
  const creatingWorkspaceRef = useRef<Promise<boolean> | null>(null);

  const createBlankWorkspace = useCallback(async () => {
    dispatch({ type: 'STATUS', status: 'Initializing workspace...' });
    try {
      clearActiveFileHandle();
      const circuitId = await api.uploadIpesString(BLANK_CIRCUIT_IPES, 'Untitled.ipes');
      attachSubscription(circuitId);
      await refresh(circuitId);
      setSavedVersion(versionRef.current);
      setGraphRegsDirty(false);
      return true;
    } catch (e) {
      reportError(e);
      return false;
    } finally {
      creatingWorkspaceRef.current = null;
    }
  }, [attachSubscription, refresh, reportError]);

  const ensureWorkspace = useCallback(() => {
    if (stateRef.current.circuitId) {
      return Promise.resolve(true);
    }
    creatingWorkspaceRef.current ??= createBlankWorkspace();
    return creatingWorkspaceRef.current;
  }, [createBlankWorkspace]);

  // Automatically initialize a blank workspace on initial page load / reload
  useEffect(() => {
    void ensureWorkspace();
  }, [ensureWorkspace]);

  const arm = useCallback(
    async (entry: CatalogEntry) => {
      // Components flagged disabled in the schema (motors, thermal modules)
      // have no engine model yet — refuse to arm them so nobody expects a
      // working simulation from a placed part.
      if (getComponentMeta(entry.type, entry.family, entry.name).disabled) {
        dispatch({
          type: 'STATUS',
          status: `⚠️ ${getComponentMeta(entry.type, entry.family, entry.name).displayName} is not available yet — this component type is planned, but the engine cannot simulate it at the moment`,
        });
        return;
      }
      const ready = await ensureWorkspace();
      if (!ready) return;
      dispatch({ type: 'ARM', componentType: entry.type, family: entry.family });
    },
    [ensureWorkspace],
  );

  const cancel = useCallback(() => dispatch({ type: 'CANCEL' }), []);
  const toggleWireMode = useCallback(() => dispatch({ type: 'TOGGLE_WIRE_MODE' }), []);
  const toggleProbeMode = useCallback(() => dispatch({ type: 'TOGGLE_PROBE_MODE' }), []);
  const setProbeRefNet = useCallback((netName: string | null) => dispatch({ type: 'SET_PROBE_REF_NET', netName }), []);

  const placeGhost = useCallback(
    (x: number, y: number, orientation?: number, typeOverride?: number, familyOverride?: string) => {
      const ghost = stateRef.current.ghost;
      const circuitId = stateRef.current.circuitId;
      const type = typeOverride !== undefined ? typeOverride : ghost?.type;
      const family = familyOverride || ghost?.family || 'LK';
      const orient = orientation !== undefined ? orientation : (ghost?.orientation || 503);

      if (type === undefined || !circuitId) return;

      // Block body-on-body / terminal-in-body placements: stacked components
      // silently short in the netlist. The ghost stays armed so the user can
      // reposition instead of re-selecting from the palette.
      const conflict = findPlacementConflict(
        { type, family, position: [x, y], orientation: orient },
        stateRef.current.components,
      );
      if (conflict) {
        dispatch({
          type: 'STATUS',
          status: `⚠️ Cannot place here — overlaps ${conflict}. Move to a free spot.`,
        });
        return;
      }

      dispatch({ type: 'CANCEL' });
      const defaultParams =
        type === CTRL_TYPE.SCRIPT || type === CTRL_TYPE.LEGACY_JAVA_FUNCTION
          ? { sourceCode: 'yOUT[0] = xIN[0];', anzXIN: 1, anzYOUT: 1 }
          : undefined;

      withLocalMutation(() =>
        api.createComponent(circuitId, {
          family,
          type,
          x,
          y,
          orientation: orient,
          parameters: defaultParams,
        }),
      )
        .then((msg) => {
          const payload = msg.payload as ComponentPayload;
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          dispatch({
            type: 'COMPONENT_UPSERT',
            component: toEditorComponent(payload, family),
            version: msg.modelVersion,
          });
          dispatch({ type: 'SELECT', name: payload.name, additive: false });
          dispatch({ type: 'PANEL_FOR', name: payload.name });
        })
        .catch(reportError);
    },
    [reportError, withLocalMutation],
  );

  const setLabel = useCallback(
    (component: string, side: 'x' | 'y', indexOrLabel: number | string, maybeLabel?: string) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      const index = typeof indexOrLabel === 'number' ? indexOrLabel : 0;
      const label = typeof indexOrLabel === 'number' ? (maybeLabel ?? '') : indexOrLabel;

      const existing = stateRef.current.components.find((c) => c.name === component);
      const oldLabel = existing
        ? (side === 'x' ? existing.inputLabels?.[index] : existing.outputLabels?.[index]) || ''
        : '';

      withLocalMutation(() => api.setNodeLabel(circuitId, component, index, side, label))
        .then((msg) => {
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          if (existing) {
            const arr = side === 'x' ? [...(existing.inputLabels ?? [])] : [...(existing.outputLabels ?? [])];
            while (arr.length <= index) {
              arr.push('');
            }
            arr[index] = label;
            const updated =
              side === 'x'
                ? { ...existing, inputLabels: arr }
                : { ...existing, outputLabels: arr };
            dispatch({ type: 'COMPONENT_UPSERT', component: updated, version: msg.modelVersion });

            // NOTE: no wire re-binding on scope channel changes. Multi-pin
            // blocks are ANCHORED and append-only (channel 1 on the anchor
            // row, further channels below), so adding a channel appends a
            // new pin and never moves — or re-jogs — any existing wire.

            // If an output signal / probe terminal or input label is renamed, automatically propagate to consumer Scope channels, GraphRegisters & wires
            if (oldLabel && label && oldLabel !== label) {
              const regs = stateRef.current.graphRegisters || [];
              let regsChanged = false;
              const nextRegs = regs.map((reg) => {
                const hasSig = reg.signals.includes(oldLabel);
                const hasGraph = reg.signalGraphs && oldLabel in reg.signalGraphs;
                const hasHidden = reg.hiddenSignals.includes(oldLabel);
                if (!hasSig && !hasGraph && !hasHidden) return reg;
                regsChanged = true;
                const nextSignals = Array.from(
                  new Set(reg.signals.map((s) => (s === oldLabel ? label : s))),
                );
                const nextSignalGraphs = { ...reg.signalGraphs };
                if (hasGraph) {
                  nextSignalGraphs[label] = nextSignalGraphs[oldLabel];
                  delete nextSignalGraphs[oldLabel];
                }
                const nextHidden = Array.from(
                  new Set(reg.hiddenSignals.map((s) => (s === oldLabel ? label : s))),
                );
                return {
                  ...reg,
                  signals: nextSignals,
                  signalGraphs: nextSignalGraphs,
                  hiddenSignals: nextHidden,
                };
              });
              if (regsChanged) {
                dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: nextRegs });
                withLocalMutation(() => api.setGraphRegisters(circuitId, nextRegs))
                  .then((regMsg) => {
                    versionRef.current = Math.max(versionRef.current, regMsg.modelVersion);
                  })
                  .catch(() => { /* ALLOWED: optimistic background sync; primary mutation reports errors */ });
              }
            }

            if (side === 'y' && oldLabel && label && oldLabel !== label) {
              for (const other of stateRef.current.components) {
                if (isScopeComponent(other) && other.inputLabels) {
                  other.inputLabels.forEach((chSig, chIdx) => {
                    if (chSig === oldLabel) {
                      setLabel(other.name, 'x', chIdx, label);
                    }
                  });
                }
              }
              stateRef.current.wires.forEach((w, wIdx) => {
                if (w.label === oldLabel) {
                  withLocalMutation(() => api.patchConnection(circuitId, wIdx, { label }))
                    .then((wireMsg) => {
                      const payload = wireMsg.payload as WirePayload;
                      versionRef.current = Math.max(versionRef.current, wireMsg.modelVersion);
                      dispatch({
                        type: 'WIRE_PATCHED',
                        index: wIdx,
                        points: payload.points,
                        label: payload.label,
                        version: wireMsg.modelVersion,
                      });
                    })
                    .catch(() => { /* ALLOWED: optimistic background sync; primary mutation reports errors */ });
                }
              });
            }
          }
        })
        .catch(reportError);
    },
    [reportError, withLocalMutation],
  );

  /**
   * Removes a terminal label entirely (e.g. dropping a scope channel): the
   * labels above shift down and the label array shrinks by one, on both the
   * optimistic copy and the server model. The attached wiring follows the
   * anchored pin block deterministically: the removed channel's own wire is
   * deleted, wires on the pins BELOW shift up one slot, and nothing above
   * the removed slot moves at all.
   */
  const removeLabel = useCallback(
    (component: string, side: 'x' | 'y', index: number) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      const existing = stateRef.current.components.find((c) => c.name === component);
      if (!existing) return;
      const labels = side === 'x' ? existing.inputLabels ?? [] : existing.outputLabels ?? [];
      if (labels.length <= 1 || index < 0 || index >= labels.length) return;

      // Plan the wire edits against the PRE-removal component (its pin
      // count defines the "before" grid), then apply: patches first (wire
      // indices stay valid), deletions last, highest index first.
      const plan = side === 'x' && isScopeComponent(existing)
        ? planChannelRemovalWireEdits(existing, index, stateRef.current.wires)
        : { deletions: [], rebinds: [] };

      const remaining = labels.filter((_, i) => i !== index);
      const updated =
        side === 'x'
          ? { ...existing, inputLabels: remaining }
          : { ...existing, outputLabels: remaining };
      dispatch({ type: 'COMPONENT_UPSERT', component: updated, version: versionRef.current });

      const applyWirePlan = async () => {
        for (const rebind of plan.rebinds) {
          try {
            const wireMsg = await withLocalMutation(() =>
              api.patchConnection(circuitId, rebind.index, { points: rebind.points }),
            );
            const payload = wireMsg.payload as WirePayload;
            versionRef.current = Math.max(versionRef.current, wireMsg.modelVersion);
            dispatch({
              type: 'WIRE_PATCHED',
              index: rebind.index,
              points: payload.points,
              label: payload.label,
              version: wireMsg.modelVersion,
            });
          } catch {
            /* the label removal refresh below reconciles on failure */
          }
        }
        for (const wireIdx of [...plan.deletions].sort((a, b) => b - a)) {
          try {
            const msg = await withLocalMutation(() => api.deleteConnection(circuitId, wireIdx));
            versionRef.current = Math.max(versionRef.current, msg.modelVersion);
            dispatch({ type: 'WIRE_DELETED', index: wireIdx, version: msg.modelVersion });
          } catch {
            /* ignore */
          }
        }
      };
      void applyWirePlan();

      withLocalMutation(() => api.removeNodeLabel(circuitId, component, index, side))
        .then((msg) => {
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
        })
        .catch((e) => {
          reportError(e);
          void refresh(circuitId);
        });
    },
    [refresh, reportError, withLocalMutation],
  );

  const checkAndPropagateScopeWire = useCallback(
    (points: number[][]) => {
      if (!points || points.length < 2) return;
      const pStart = { x: points[0][0], y: points[0][1] };
      const pEnd = { x: points[points.length - 1][0], y: points[points.length - 1][1] };
      const components = stateRef.current.components;

      let scopeComp: (typeof components)[number] | null = null;
      let scopeChannel = -1;
      let otherPoint: { x: number; y: number } | null = null;

      for (const comp of components) {
        if (isScopeComponent(comp)) {
          const terms = terminalPositions(comp);
          for (let i = 0; i < terms.input.length; i++) {
            const pin = terms.input[i];
            if (Math.hypot(pin.x - pEnd.x, pin.y - pEnd.y) < 0.25) {
              scopeComp = comp;
              scopeChannel = i;
              otherPoint = pStart;
              break;
            } else if (Math.hypot(pin.x - pStart.x, pin.y - pStart.y) < 0.25) {
              scopeComp = comp;
              scopeChannel = i;
              otherPoint = pEnd;
              break;
            }
          }
          if (scopeComp) break;
        }
      }

      if (!scopeComp || scopeChannel < 0 || !otherPoint) return;

      // Detect signal at otherPoint
      let detectedSignal = '';

      // 1. Check other components' outputs
      for (const comp of components) {
        if (comp.name === scopeComp.name) continue;
        const terms = terminalPositions(comp);
        for (let i = 0; i < terms.output.length; i++) {
          const pin = terms.output[i];
          if (Math.hypot(pin.x - otherPoint.x, pin.y - otherPoint.y) < 0.25) {
            const outLabel = comp.outputLabels?.[i];
            if (outLabel && outLabel.trim() && outLabel !== SENTINEL_UNSET) {
              detectedSignal = outLabel.trim();
            } else if (isVoltmeterComponent(comp)) {
              const coupled = getCoupledComponentName(comp);
              const nodeA = comp.parameters?.nodeA as string;
              const target = coupled || nodeA || comp.name;
              detectedSignal = `u_${target.replace(/[^a-zA-Z0-9]/g, '')}`;
              setLabel(comp.name, 'y', 0, detectedSignal);
            } else if (isAmmeterComponent(comp)) {
              const coupled = getCoupledComponentName(comp);
              const target = coupled || comp.name;
              detectedSignal = `i_${target.replace(/[^a-zA-Z0-9]/g, '')}`;
              setLabel(comp.name, 'y', 0, detectedSignal);
            } else {
              detectedSignal = comp.name;
            }
            break;
          }
        }
        if (detectedSignal) break;
      }

      // 2. Check labeled wires
      if (!detectedSignal) {
        for (const wire of stateRef.current.wires) {
          if (wire.label && wire.label.trim() && wire.label !== SENTINEL_UNSET) {
            for (const pt of wire.points) {
              if (Math.hypot(pt[0] - otherPoint.x, pt[1] - otherPoint.y) < 0.25) {
                detectedSignal = wire.label.trim();
                break;
              }
            }
          }
          if (detectedSignal) break;
        }
      }

      // 3. Check labeled terminals of power/control components
      if (!detectedSignal) {
        for (const comp of components) {
          const terms = terminalPositions(comp);
          for (let i = 0; i < terms.input.length; i++) {
            if (Math.hypot(terms.input[i].x - otherPoint.x, terms.input[i].y - otherPoint.y) < 0.25) {
              const lbl = comp.inputLabels?.[i];
              if (lbl && lbl.trim() && lbl !== SENTINEL_UNSET) detectedSignal = lbl.trim();
              break;
            }
          }
          if (detectedSignal) break;
          for (let i = 0; i < terms.output.length; i++) {
            if (Math.hypot(terms.output[i].x - otherPoint.x, terms.output[i].y - otherPoint.y) < 0.25) {
              const lbl = comp.outputLabels?.[i];
              if (lbl && lbl.trim() && lbl !== SENTINEL_UNSET) detectedSignal = lbl.trim();
              break;
            }
          }
          if (detectedSignal) break;
        }
      }

      if (detectedSignal) {
        setLabel(scopeComp.name, 'x', scopeChannel, detectedSignal);
        dispatch({
          type: 'STATUS',
          status: `Connected signal '${detectedSignal}' to ${scopeComp.name} CH${scopeChannel + 1}`,
        });
      }
    },
    [setLabel],
  );

  const finishWire = useCallback(
    (points: number[][]) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      const wireType = stateRef.current.wireFamily || 'LK';
      withLocalMutation(() => api.createConnection(circuitId, { type: wireType, points }))
        .then((msg) => {
          const payload = msg.payload as WirePayload;
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          dispatch({ type: 'WIRE_CREATED', wire: payload, version: msg.modelVersion });
          checkAndPropagateScopeWire(points);
        })
        .catch(reportError);
    },
    [checkAndPropagateScopeWire, reportError, withLocalMutation],
  );

  const commitMove = useCallback(
    (
      moves: { name: string; x: number; y: number }[],
      wirePatches?: { index: number; points: number[][] }[],
      postStatus?: string,
    ) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      withLocalMutation(async () => {
        const messages = await Promise.all(
          moves.map((move) =>
            api.patchComponent(circuitId, move.name, { x: move.x, y: move.y }),
          ),
        );
        for (const m of messages) {
          recordLocalVersion(m.modelVersion);
        }
        // persist any orthogonally adjusted wires before refreshing
        if (wirePatches && wirePatches.length > 0) {
          const wireMessages = await Promise.all(
            wirePatches.map((wp) =>
              api.patchConnection(circuitId, wp.index, { points: wp.points }),
            ),
          );
          for (const wm of wireMessages) {
            recordLocalVersion(wm.modelVersion);
          }
        }
        await refresh(circuitId);
        dispatch({
          type: 'STATUS',
          status: postStatus ?? `${moves.length} component(s) moved`,
        });
      }).catch((e) => {
        reportError(e);
        refresh(circuitId);
      });
    },
    [recordLocalVersion, refresh, reportError, withLocalMutation],
  );

  const rotateComponent = useCallback(
    (name: string, ccw = false) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      const comp = stateRef.current.components.find((c) => c.name === name);
      if (!comp) return;

      const nextOrient = nextOrientation(comp.orientation, ccw);
      const oldTerms = terminalPositions(comp);
      const newTerms = terminalPositions({ ...comp, orientation: nextOrient });

      const terminalDeltas = new Map<string, { dx: number; dy: number }>();
      oldTerms.input.forEach((oldPt, i) => {
        const newPt = newTerms.input[i];
        if (newPt) {
          terminalDeltas.set(`${oldPt.x},${oldPt.y}`, {
            dx: newPt.x - oldPt.x,
            dy: newPt.y - oldPt.y,
          });
        }
      });
      oldTerms.output.forEach((oldPt, j) => {
        const newPt = newTerms.output[j];
        if (newPt) {
          terminalDeltas.set(`${oldPt.x},${oldPt.y}`, {
            dx: newPt.x - oldPt.x,
            dy: newPt.y - oldPt.y,
          });
        }
      });

      const staticTerminalSet = new Set<string>();
      for (const c of stateRef.current.components) {
        if (c.name === name) continue;
        const terms = terminalPositions(c);
        for (const t of [...terms.input, ...terms.output]) {
          staticTerminalSet.add(`${t.x},${t.y}`);
        }
      }
      for (const w of stateRef.current.wires) {
        if (!w.points || w.points.length === 0) continue;
        const p0 = `${w.points[0][0]},${w.points[0][1]}`;
        const pEnd = `${w.points[w.points.length - 1][0]},${w.points[w.points.length - 1][1]}`;
        if (!terminalDeltas.has(p0) && !terminalDeltas.has(pEnd)) {
          staticTerminalSet.add(p0);
          staticTerminalSet.add(pEnd);
        }
      }

      const wirePatches: { index: number; points: number[][] }[] = [];
      const updatedWires = stateRef.current.wires.map((wire) => {
        if (!wire.points || wire.points.length < 2) return wire;
        const touchesRotated = wire.points.some((pt) => terminalDeltas.has(`${pt[0]},${pt[1]}`));
        if (touchesRotated) {
          const newPoints = routeWireWithAnchors(wire.points, terminalDeltas, staticTerminalSet, 0);
          wirePatches.push({ index: wire.index, points: newPoints });
          return { ...wire, points: newPoints };
        }
        return wire;
      });

      // Rotation slides corners locally; re-check the changed wires against
      // component bodies and untouched wires so they do not land on top of them.
      const changedIdx: number[] = [];
      updatedWires.forEach((w, i) => {
        if (w !== stateRef.current.wires[i]) {
          changedIdx.push(i);
        }
      });
      if (changedIdx.length > 0) {
        const rotatedComponents = stateRef.current.components.map((c) =>
          c.name === name ? { ...c, orientation: nextOrient } : c,
        );
        const changed = new Set(changedIdx);
        const slidRoutes = changedIdx.map((i) => updatedWires[i].points);
        const staticRoutes = updatedWires
          .filter((_, i) => !changed.has(i))
          .map((w) => w.points);
        const pinnedAnchorSets = changedIdx.map((i) => {
          const set = new Set<string>();
          for (const p of stateRef.current.wires[i]?.points || []) {
            set.add(`${p[0]},${p[1]}`);
          }
          return set;
        });
        const deconflicted = deconflictMovedWires(slidRoutes, staticRoutes, rotatedComponents, pinnedAnchorSets);
        changedIdx.forEach((wi, k) => {
          const previous = wirePatches.find((wp) => wp.index === updatedWires[wi].index);
          if (previous) {
            previous.points = deconflicted[k];
          }
          updatedWires[wi] = { ...updatedWires[wi], points: deconflicted[k] };
        });
      }

      dispatch({
        type: 'ROTATE_COMPONENT',
        name,
        orientation: nextOrient,
        wires: updatedWires,
      });

      withLocalMutation(async () => {
        const msg = await api.patchComponent(circuitId, name, { orientation: nextOrient });
        recordLocalVersion(msg.modelVersion);
        if (wirePatches.length > 0) {
          const wireMessages = await Promise.all(
            wirePatches.map((wp) =>
              api.patchConnection(circuitId, wp.index, { points: wp.points }),
            ),
          );
          for (const wm of wireMessages) {
            recordLocalVersion(wm.modelVersion);
          }
        }
        await refresh(circuitId);
      }).catch(reportError);
    },
    [recordLocalVersion, refresh, reportError, withLocalMutation],
  );

  const deleteComponent = useCallback(
    (name: string) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;

      const regs = stateRef.current.graphRegisters || [];
      const { nextRegs, changed } = cleanGraphRegistersForDeletedComponents(regs, [name]);
      if (changed) {
        dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: nextRegs });
        withLocalMutation(() => api.setGraphRegisters(circuitId, nextRegs)).catch(() => { /* ALLOWED: optimistic graph-register sync; primary mutation reports errors */ });
      }

      withLocalMutation(() => api.deleteComponent(circuitId, name))
        .then((msg) => {
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          dispatch({ type: 'COMPONENT_DELETED', name, version: msg.modelVersion });
        })
        .catch(reportError);
    },
    [reportError, withLocalMutation],
  );

  const deleteWire = useCallback(
    (index: number) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      withLocalMutation(() => api.deleteConnection(circuitId, index))
        .then((msg) => {
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          dispatch({ type: 'WIRE_DELETED', index, version: msg.modelVersion });
          void refresh(circuitId);
        })
        .catch(reportError);
    },
    [refresh, reportError, withLocalMutation],
  );

  const patchWirePoints = useCallback(
    (index: number, points: number[][]) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      withLocalMutation(() => api.patchConnection(circuitId, index, { points }))
        .then((msg) => {
          const payload = msg.payload as WirePayload;
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          dispatch({
            type: 'WIRE_PATCHED',
            index,
            points: payload.points,
            label: payload.label,
            version: msg.modelVersion,
          });
        })
        .catch((e) => {
          reportError(e);
          void refresh(circuitId);
        });
    },
    [refresh, reportError, withLocalMutation],
  );

  const flipWire = useCallback(
    (index: number) => {
      const wire = stateRef.current.wires.find((w) => w.index === index);
      if (!wire) return;
      const flipped = flipRoute(wire.points);
      const dense = densePoints(flipped.map(([x, y]) => ({ x, y }))).map((pt) => [pt.x, pt.y]);
      patchWirePoints(index, dense);
    },
    [patchWirePoints],
  );

  const labelWire = useCallback(
    (index: number, label: string) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return;
      const oldLabel = stateRef.current.wires[index]?.label || '';
      withLocalMutation(() => api.patchConnection(circuitId, index, { label }))
        .then((msg) => {
          const payload = msg.payload as WirePayload;
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          dispatch({
            type: 'WIRE_PATCHED',
            index,
            points: payload.points,
            label: payload.label,
            version: msg.modelVersion,
          });
          if (oldLabel && label && oldLabel !== label) {
            const regs = stateRef.current.graphRegisters || [];
            let regsChanged = false;
            const nextRegs = regs.map((reg) => {
              const hasSig = reg.signals.includes(oldLabel);
              const hasGraph = reg.signalGraphs && oldLabel in reg.signalGraphs;
              const hasHidden = reg.hiddenSignals.includes(oldLabel);
              if (!hasSig && !hasGraph && !hasHidden) return reg;
              regsChanged = true;
              const nextSignals = Array.from(
                new Set(reg.signals.map((s) => (s === oldLabel ? label : s))),
              );
              const nextSignalGraphs = { ...reg.signalGraphs };
              if (hasGraph) {
                nextSignalGraphs[label] = nextSignalGraphs[oldLabel];
                delete nextSignalGraphs[oldLabel];
              }
              const nextHidden = Array.from(
                new Set(reg.hiddenSignals.map((s) => (s === oldLabel ? label : s))),
              );
              return {
                ...reg,
                signals: nextSignals,
                signalGraphs: nextSignalGraphs,
                hiddenSignals: nextHidden,
              };
            });
            if (regsChanged) {
              dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: nextRegs });
              withLocalMutation(() => api.setGraphRegisters(circuitId, nextRegs))
                .then((regMsg) => {
                  versionRef.current = Math.max(versionRef.current, regMsg.modelVersion);
                })
                .catch(() => { /* ALLOWED: optimistic background sync; primary mutation reports errors */ });
            }
          }
        })
        .catch(reportError);
    },
    [reportError, withLocalMutation],
  );

  const deleteSelection = useCallback(async () => {
    const current = stateRef.current;
    const circuitId = current.circuitId;
    if (!circuitId) return;

    const wireIndicesToDelete = current.selectedWires && current.selectedWires.length > 0
      ? [...current.selectedWires]
      : current.selectedWire !== null
        ? [current.selectedWire]
        : [];

    wireIndicesToDelete.sort((a, b) => b - a);

    try {
      await withLocalMutation(async () => {
        if (current.selection.length > 0) {
          const regs = current.graphRegisters || [];
          const { nextRegs, changed } = cleanGraphRegistersForDeletedComponents(regs, current.selection);
          if (changed) {
            dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: nextRegs });
            try {
              const regMsg = await api.setGraphRegisters(circuitId, nextRegs);
              recordLocalVersion(regMsg?.modelVersion);
            } catch {
              // ignore graph register cleanup failure during delete
            }
          }
        }
        for (const name of current.selection) {
          const msg = await api.deleteComponent(circuitId, name);
          recordLocalVersion(msg.modelVersion);
          dispatch({ type: 'COMPONENT_DELETED', name, version: msg.modelVersion });
        }
        for (const index of wireIndicesToDelete) {
          const msg = await api.deleteConnection(circuitId, index);
          recordLocalVersion(msg.modelVersion);
          dispatch({ type: 'WIRE_DELETED', index, version: msg.modelVersion });
        }
      });
    } catch (e) {
      reportError(e);
    } finally {
      void refresh(circuitId);
    }
  }, [recordLocalVersion, refresh, reportError, withLocalMutation]);

  const duplicateSelection = useCallback(async () => {
    const current = stateRef.current;
    const circuitId = current.circuitId;
    if (!circuitId || current.selection.length === 0) return;

    const clones: string[] = [];
    await withLocalMutation(async () => {
      for (const name of current.selection) {
        const comp = current.components.find((c) => c.name === name);
        if (!comp) continue;
        try {
          const msg = await api.createComponent(circuitId, {
            family: comp.family,
            type: comp.type,
            x: comp.position[0] + 2,
            y: comp.position[1] + 2,
            orientation: comp.orientation,
          });
          const payload = msg.payload as ComponentPayload;
          recordLocalVersion(msg.modelVersion);
          const newComp = toEditorComponent(payload, comp.family);
          if (comp.parameters && Object.keys(comp.parameters).length > 0) {
            const patchMsg = await api.patchComponent(circuitId, payload.name, {
              parameters: comp.parameters as Record<string, number>,
            });
            recordLocalVersion(patchMsg.modelVersion);
            newComp.parameters = { ...comp.parameters };
          }
          dispatch({
            type: 'COMPONENT_UPSERT',
            component: newComp,
            version: versionRef.current,
          });
          clones.push(payload.name);
        } catch (e) {
          reportError(e);
        }
      }
    });

    if (clones.length > 0) {
      dispatch({ type: 'CLEAR_SELECTION' });
      for (const name of clones) {
        dispatch({ type: 'SELECT', name, additive: true });
      }
      dispatch({ type: 'PANEL_FOR', name: clones[0] });
    }
  }, [recordLocalVersion, reportError, withLocalMutation]);

  const nudgeTimerRef = useRef<number | null>(null);
  const pendingNudgesRef = useRef<Record<string, { x: number; y: number }>>({});

  const nudgeSelection = useCallback(
    (dx: number, dy: number) => {
      const current = stateRef.current;
      if (current.selection.length === 0 || !current.circuitId) return;

      dispatch({ type: 'SELECTION_NUDGE', dx, dy });

      for (const name of current.selection) {
        const comp = current.components.find((c) => c.name === name);
        if (!comp) continue;
        const currentPos = pendingNudgesRef.current[name] || { x: comp.position[0], y: comp.position[1] };
        pendingNudgesRef.current[name] = { x: currentPos.x + dx, y: currentPos.y + dy };
      }

      if (nudgeTimerRef.current !== null) {
        clearTimeout(nudgeTimerRef.current);
      }

      nudgeTimerRef.current = window.setTimeout(() => {
        const moves = Object.entries(pendingNudgesRef.current).map(([name, pos]) => ({
          name,
          x: pos.x,
          y: pos.y,
        }));
        pendingNudgesRef.current = {};
        if (moves.length > 0) {
          // SELECTION_NUDGE already slid wire ends along with the moved
          // components in local state — persist them, or the post-commit
          // refresh would snap the wires back to their pre-nudge routes.
          const movedNames = new Set(moves.map((m) => m.name));
          const terminalSet = new Set<string>();
          for (const comp of stateRef.current.components) {
            if (!movedNames.has(comp.name)) continue;
            const terms = terminalPositions(comp);
            for (const t of [...terms.input, ...terms.output]) {
              terminalSet.add(`${t.x},${t.y}`);
            }
          }
          const wirePatches = stateRef.current.wires
            .filter((w) => {
              if (!w.points || w.points.length < 2) return false;
              const startKey = `${w.points[0][0]},${w.points[0][1]}`;
              const endKey = `${w.points[w.points.length - 1][0]},${w.points[w.points.length - 1][1]}`;
              return terminalSet.has(startKey) || terminalSet.has(endKey);
            })
            .map((w) => ({ index: w.index, points: w.points }));
          commitMove(moves, wirePatches);
        }
      }, 400);
    },
    [commitMove],
  );

  const undo = useCallback(async () => {
    const circuitId = stateRef.current.circuitId;
    if (!circuitId) return;
    try {
      const msg = await withLocalMutation(() => api.undo(circuitId));
      versionRef.current = Math.max(versionRef.current, msg.modelVersion);
      setScriptCompileErrors({});
      await refresh(circuitId);
      dispatch({ type: 'STATUS', status: 'Undo applied' });
    } catch (e) {
      reportError(e);
    }
  }, [refresh, reportError, withLocalMutation]);

  const redo = useCallback(async () => {
    const circuitId = stateRef.current.circuitId;
    if (!circuitId) return;
    try {
      const msg = await withLocalMutation(() => api.redo(circuitId));
      versionRef.current = Math.max(versionRef.current, msg.modelVersion);
      setScriptCompileErrors({});
      await refresh(circuitId);
      dispatch({ type: 'STATUS', status: 'Redo applied' });
    } catch (e) {
      reportError(e);
    }
  }, [refresh, reportError, withLocalMutation]);

  const saveAs = useCallback(
    async (suggestedName?: string) => {
      const current = stateRef.current;
      if (!current.circuitId) return;
      const cleanName = (suggestedName || current.filename || 'circuit.ipes').trim();
      const name = cleanName.endsWith('.ipes') ? cleanName : `${cleanName}.ipes`;
      try {
        if (hasNativeFileSystemAccess()) {
          const resp = await fetch(api.apiBase() + `/circuits/${current.circuitId}/ipes`);
          if (!resp.ok) throw new Error('Failed to export circuit');
          const blob = await resp.blob();
          const base64 = api.toBase64(new Uint8Array(await blob.arrayBuffer()));
          const chosenPath = await saveFileNative(base64, name, current.filePath);
          if (chosenPath) {
            const newFilename = chosenPath.split(/[/\\]/).pop() || name;
            dispatch({ type: 'SET_FILENAME', filename: newFilename, filePath: chosenPath });
            if (isDesktop() && (chosenPath.includes('/') || chosenPath.includes('\\'))) {
              await api.updateCircuitFilePath(current.circuitId, chosenPath).catch(() => {
                /* ALLOWED: best-effort sync when running against an older backend */
              });
            }
            setSavedVersion(versionRef.current);
            setGraphRegsDirty(false);
            addRecentFile(newFilename, base64, current.components.length, chosenPath);
            dispatch({ type: 'STATUS', status: `Saved as ${newFilename}` });
          }
          return;
        }
        await api.downloadIpes(current.circuitId, name);
        dispatch({ type: 'SET_FILENAME', filename: name, filePath: null });
        setSavedVersion(versionRef.current);
        setGraphRegsDirty(false);
        try {
          const resp = await fetch(api.apiBase() + `/circuits/${current.circuitId}/ipes`);
          if (resp.ok) {
            const blob = await resp.blob();
            const base64 = api.toBase64(new Uint8Array(await blob.arrayBuffer()));
            addRecentFile(name, base64, current.components.length, null);
          }
        } catch {
          // best effort cache update
        }
        dispatch({ type: 'STATUS', status: `Saved as ${name}` });
      } catch (e) {
        reportError(e);
      }
    },
    [reportError],
  );

  const save = useCallback(async () => {
    const current = stateRef.current;
    if (!current.circuitId) return;
    if (hasActiveFileTarget(current.filePath)) {
      try {
        const resp = await fetch(api.apiBase() + `/circuits/${current.circuitId}/ipes`);
        if (!resp.ok) throw new Error('Failed to export circuit');
        const blob = await resp.blob();
        const base64 = api.toBase64(new Uint8Array(await blob.arrayBuffer()));
        const savedOk = await saveFileDirectNative(current.filePath || current.filename, base64);
        if (savedOk) {
          setSavedVersion(versionRef.current);
          setGraphRegsDirty(false);
          addRecentFile(current.filename, base64, current.components.length, current.filePath);
          dispatch({ type: 'STATUS', status: `Saved ${current.filename}` });
          return;
        }
      } catch (e) {
        reportError(e);
        return;
      }
    }
    await saveAs(current.filename || 'circuit.ipes');
  }, [reportError, saveAs]);

  const rename = useCallback(
    (name: string, newName: string) => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId || !newName || newName === name) return;

      const regs = stateRef.current.graphRegisters || [];
      const { nextRegs, changed } = propagateComponentRenameToGraphRegisters(regs, name, newName);
      if (changed) {
        dispatch({ type: 'SET_GRAPH_REGISTERS', graphRegisters: nextRegs });
        withLocalMutation(() => api.setGraphRegisters(circuitId, nextRegs)).catch(() => { /* ALLOWED: optimistic graph-register sync; primary mutation reports errors */ });
      }

      withLocalMutation(() => api.patchComponent(circuitId, name, { newName }))
        .then(async (msg) => {
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          setScriptCompileErrors((prev) => {
            if (!(name in prev)) return prev;
            const next = { ...prev };
            delete next[name];
            return next;
          });
          await refresh(circuitId);
        })
        .catch(reportError);
    },
    [refresh, reportError, withLocalMutation],
  );

  const resizeComponent = useCallback(
    (name: string, width: number, height: number, x?: number, y?: number) => {
      const circuitId = stateRef.current.circuitId;
      const existing = stateRef.current.components.find((c) => c.name === name);
      if (!circuitId || !existing) return;

      const newPos: [number, number] = [
        x !== undefined ? x : existing.position[0],
        y !== undefined ? y : existing.position[1],
      ];

      // Optimistic local store update for immediate flicker-free feedback
      dispatch({
        type: 'COMPONENT_UPSERT',
        component: {
          ...existing,
          position: newPos,
          parameters: {
            ...existing.parameters,
            width,
            height,
          },
        },
        version: stateRef.current.modelVersion,
      });

      const patch: ComponentPatch = {
        parameters: { width, height },
      };
      if (x !== undefined) patch.x = x;
      if (y !== undefined) patch.y = y;

      withLocalMutation(() => api.patchComponent(circuitId, name, patch))
        .then((msg) => {
          const payload = msg.payload as ComponentPayload;
          versionRef.current = Math.max(versionRef.current, msg.modelVersion);
          const cur = stateRef.current.components.find((c) => c.name === name);
          if (cur) {
            dispatch({
              type: 'COMPONENT_UPSERT',
              component: {
                ...cur,
                position: payload.position ?? cur.position,
                orientation: payload.orientation ?? cur.orientation,
                parameters: {
                  ...cur.parameters,
                  ...payload.parameters,
                  width,
                  height,
                },
              },
              version: msg.modelVersion,
            });
          }
        })
        .catch(reportError);
    },
    [reportError, withLocalMutation],
  );

  const patchParameters = useCallback(
    async (name: string, parameters: Record<string, number | string | boolean>): Promise<boolean> => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return false;
      try {
        const msg = await withLocalMutation(() =>
          api.patchComponent(circuitId, name, { parameters }),
        );
        const payload = msg.payload as ComponentPayload;
        versionRef.current = Math.max(versionRef.current, msg.modelVersion);
        const existing = stateRef.current.components.find((c) => c.name === name);
        if (existing) {
          const scriptTouched =
            'sourceCode' in parameters ||
            'staticCode' in parameters ||
            'staticVariables' in parameters ||
            'blockConfig' in parameters;
          if (isScriptComponent(existing) && scriptTouched) {
            setScriptCompileErrors((prev) => {
              if (msg.compileError) {
                return { ...prev, [name]: msg.compileError };
              }
              if (name in prev) {
                const next = { ...prev };
                delete next[name];
                return next;
              }
              return prev;
            });
          }
          dispatch({
            type: 'COMPONENT_UPSERT',
            component: {
              ...existing,
              position: payload.position,
              orientation: payload.orientation,
              parameters: payload.parameters,
            },
            version: msg.modelVersion,
          });

          // Script terminal-count change: the anchored pin block is
          // append-only — growing appends pins below (no wire edits);
          // shrinking deletes only the wires of the pins that cease to
          // exist. Wires on surviving pins never move.
          if (isScriptComponent(existing)) {
            const origWires = stateRef.current.wires;
            const deletions = new Set<number>();
            for (const termKey of ['anzXIN', 'anzYOUT'] as const) {
              const val = parameters[termKey];
              if (typeof val !== 'number') continue;
              const plan = planTerminalCountWireEdits(
                existing,
                termKey === 'anzXIN' ? 'x' : 'y',
                val,
                origWires,
              );
              for (const wireIdx of plan.deletions) {
                deletions.add(wireIdx);
              }
            }
            for (const wireIdx of [...deletions].sort((a, b) => b - a)) {
              try {
                const delMsg = await withLocalMutation(() =>
                  api.deleteConnection(circuitId, wireIdx),
                );
                versionRef.current = Math.max(versionRef.current, delMsg.modelVersion);
                dispatch({ type: 'WIRE_DELETED', index: wireIdx, version: delMsg.modelVersion });
              } catch {
                /* ALLOWED: optimistic background sync; primary mutation reports errors */
              }
            }
          }
        }
        return true;
      } catch (e) {
        reportError(e);
        return false;
      }
    },
    [reportError, withLocalMutation],
  );

  const setParameter = useCallback(
    async (name: string, key: string, value: number | string | boolean): Promise<void> => {
      await patchParameters(name, { [key]: value });
    },
    [patchParameters],
  );

  const attachNativeLibrary = useCallback(
    async (componentName: string, fileOrPayload: File | OpenFilePayload): Promise<boolean> => {
      const circuitId = stateRef.current.circuitId;
      if (!circuitId) return false;
      try {
        const isPayload = !(fileOrPayload instanceof File);
        const fileName = fileOrPayload.name;
        const diskPath = isPayload ? fileOrPayload.path : undefined;
        const useDiskPath = isNativeLibraryDiskPath(diskPath);
        const desiredLibPath = resolveNativeLibraryPath(stateRef.current.filePath, diskPath, fileName);

        if (useDiskPath) {
          // Desktop payload: load directly from disk. Staging would shadow the
          // original file with a flat copy and hide rebuilds or same-named libs.
          dispatch({ type: 'STATUS', status: `Attaching native library '${fileName}'...` });
        } else {
          dispatch({ type: 'STATUS', status: `Uploading native library ${fileName}...` });
          const base64 = isPayload
            ? fileOrPayload.base64
            : await api.fileToBase64(fileOrPayload);
          await api.uploadNativeLibrary(circuitId, fileName, base64);
        }
        const existing = stateRef.current.components.find((c) => c.name === componentName);
        const currentLib = String(existing?.parameters?.['libraryPath'] ?? '');
        if (!currentLib.trim() || currentLib.trim() !== desiredLibPath) {
          const patched = await patchParameters(componentName, { libraryPath: desiredLibPath });
          if (!patched) return false;
        }
        setSimWarnings((prev) => prev.filter((w) => !w.includes('NATIVEC_LOAD_ERROR')));
        dispatch({
          type: 'STATUS',
          status: `Attached native library '${desiredLibPath}' — press Run (F5) to simulate`,
        });
        return true;
      } catch (e) {
        reportError(e);
        return false;
      }
    },
    [patchParameters, reportError, setSimWarnings],
  );

  const isBlankUntitled =
    !state.filePath &&
    (!state.filename || state.filename === 'Untitled.ipes') &&
    state.components.length === 0 &&
    state.wires.length === 0;
  const isDirty =
    Boolean(state.circuitId) &&
    !isBlankUntitled &&
    (state.modelVersion !== savedVersion || graphRegsDirty);

  return {
    state,
    dispatch,
    catalog,
    wsConnected,
    isDirty,
    agentActivity,
    simState,
    scriptCompileErrors,
    actions: {
      open,
      openContent,
      openBase64,
      openRecent,
      newCircuit,
      arm,
      cancel,
      toggleWireMode,
      placeGhost,
      finishWire,
      commitMove,
      resizeComponent,
      rotateComponent,
      deleteComponent,
      deleteWire,
      patchWirePoints,
      flipWire,
      labelWire,
      deleteSelection,
      duplicateSelection,
      nudgeSelection,
      undo,
      redo,
      save,
      saveAs,
      rename,
      setParameter,
      patchParameters,
      attachNativeLibrary,
      setLabel,
      removeLabel,
      openProperties: (name: string) => dispatch({ type: 'PANEL_FOR', name }),
      runSimulation,
      cancelSimulation,
      pauseSimulation,
      resumeSimulation,
      continueSimulation,
      toggleScriptBreakpoint,
      debugStep,
      debugResume,
      updateSimSettings,
      toggleProbeMode,
      setProbeRefNet,
      addSignalToScope,
      removeSignalFromScope,
      setGraphRegisters,
      addGraphRegister,
      updateGraphRegister,
      removeGraphRegister,
    },
  };
}

function toEditorComponent(payload: ComponentPayload, family: string) {
  return {
    type: payload.type,
    name: payload.name,
    uid: payload.uid,
    family,
    position: payload.position,
    orientation: payload.orientation,
    parameters: payload.parameters,
    inputLabels: [],
    outputLabels: [],
  };
}
