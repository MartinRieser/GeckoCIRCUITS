/**
 * Full-Viewport Dedicated Script / Function Block IDE Tab (ScriptViewTab).
 *
 * Supports:
 * - Per-task code tabs (`Init` | `<task1>` | `<task2>` | `+ Task`) sharing persistent state
 * - Collapsible read-only Live Bindings preamble with click-to-insert (`in.*`, `out.*`)
 * - Pin naming table (wire net label + optional local alias + output Immediate bypass + box width)
 * - Drag-reorderable multi-task scheduler (Every Step, Fixed Hz, Pin Edge, Signal Edge, PWM Event, Divider)
 * - One-click Export as NativeC (`<block>_gecko.h` + starter `.c`)
 * - Live variable watch table displaying named `in.*` / `out.*` ports
 */
import React, { useState, useMemo } from 'react';
import type { EditorComponent, EditorWire } from '../model/types';
import type { ScriptDebugPanelState } from './PropertiesPanel';
import { ScriptCodeEditor } from './ScriptCodeEditor';
import { NativeCHeaderModal } from './NativeCHeaderModal';
import { ControlBlockPinsEditor } from './ControlBlockPinsEditor';
import { ControlBlockTasksEditor } from './ControlBlockTasksEditor';
import { extractAvailableSignals, formatEngineeringValue } from '../model/componentSchema';
import {
  BLOCK_CONFIG_PARAM_KEY,
  buildBindingsPreamble,
  createDefaultTask,
  parseControlBlockConfig,
  resolvePortNames,
  serializeControlBlockConfig,
  type ControlBlockConfig,
} from '../model/controlBlockConfig';
import {
  buildScriptWatchRows,
  clampInputTerminalCount,
  clampOutputTerminalCount,
  isDebugPausedAnywhere,
  resolveScriptPauseSnapshot,
  resolveScriptWatchSnapshot,
  useScriptBlockEditorState,
} from './scriptBlockShared';

export interface ScriptViewTabProps {
  /** The script component being edited. */
  component: EditorComponent | null;
  /** Complete list of circuit components. */
  allComponents?: EditorComponent[];
  /** Schematic wires. */
  wires?: EditorWire[];
  /** Circuit disk path (enables direct Save Header in desktop mode). */
  circuitFilePath?: string | null;
  /** Script debugging session state (breakpoints, pause snapshot, watch). */
  scriptDebug?: ScriptDebugPanelState;
  /** Callback to update component parameter. */
  onSetParameter: (name: string, key: string, value: number | string) => void;
  /** Optional atomic batch callback to update multiple parameters in a single PATCH. */
  onPatchParameters?: (
    name: string,
    parameters: Record<string, number | string>,
  ) => boolean | void | Promise<boolean | void>;
  /** Callback to update terminal net label. */
  onSetLabel?: (
    component: string,
    side: 'x' | 'y',
    indexOrLabel: number | string,
    maybeLabel?: string,
  ) => void;
  /** UI theme. */
  theme?: 'dark' | 'light';
  /** Optional compile error reported by the backend when patching this script block. */
  compileError?: string | null;
}

export function ScriptViewTab({
  component,
  allComponents = [],
  wires = [],
  circuitFilePath,
  scriptDebug: debug,
  onSetParameter,
  onPatchParameters,
  onSetLabel,
  compileError,
}: ScriptViewTabProps) {
  const [isSaved, setIsSaved] = useState(false);
  const [syntaxOpen, setSyntaxOpen] = useState(false);
  const [bindingsOpen, setBindingsOpen] = useState(true);
  const [exportModalOpen, setExportModalOpen] = useState(false);
  // Active code tab: 'init' | 'helpers' | 'legacy' | `task:${index}`
  const [activeCodeTab, setActiveCodeTab] = useState<string>('legacy');
  const [localInitCode, setLocalInitCode] = useState<string>('');
  const [localStaticCode, setLocalStaticCode] = useState<string>('');
  const [localConfig, setLocalConfig] = useState<ControlBlockConfig>(() =>
    parseControlBlockConfig(component),
  );
  const [lastSyncedCompKey, setLastSyncedCompKey] = useState<string>('');

  const editor = useScriptBlockEditorState(
    component ?? {
      type: 0,
      family: '',
      name: '',
      position: [0, 0],
      orientation: 502,
      parameters: {},
      inputLabels: [],
      outputLabels: [],
    },
  );
  const { code, setCode, inCount, setInCount, outCount, setOutCount } = editor;

  // Keep local config & init/helpers code synced when switching blocks or external edits occur
  const compKey = `${component?.name ?? ''}|${String(component?.parameters?.[BLOCK_CONFIG_PARAM_KEY] ?? '')}|${String(component?.parameters?.['staticVariables'] ?? '')}|${String(component?.parameters?.['staticCode'] ?? '')}`;
  if (component && compKey !== lastSyncedCompKey) {
    setLastSyncedCompKey(compKey);
    const parsed = parseControlBlockConfig(component);
    setLocalConfig(parsed);
    setLocalInitCode(String(component.parameters?.['staticVariables'] ?? ''));
    setLocalStaticCode(String(component.parameters?.['staticCode'] ?? ''));
    if (parsed.tasks.length > 0 && activeCodeTab === 'legacy') {
      setActiveCodeTab('task:0');
    } else if (parsed.tasks.length === 0 && activeCodeTab.startsWith('task:')) {
      setActiveCodeTab('legacy');
    }
  }

  const availableSignals = useMemo(
    () => extractAvailableSignals(allComponents, wires),
    [allComponents, wires],
  );

  const inPortNames = useMemo(
    () => resolvePortNames(component?.inputLabels, localConfig.inputPins, inCount, 'in'),
    [component?.inputLabels, localConfig.inputPins, inCount],
  );
  const outPortNames = useMemo(
    () => resolvePortNames(component?.outputLabels, localConfig.outputPins, outCount, 'out'),
    [component?.outputLabels, localConfig.outputPins, outCount],
  );
  const bindingsPreamble = useMemo(
    () => buildBindingsPreamble(inPortNames, outPortNames, localConfig),
    [inPortNames, outPortNames, localConfig],
  );

  const breakpoints = useMemo(() => {
    if (!component || !debug) return [];
    return debug.breakpoints[component.name] ?? [];
  }, [component?.name, debug?.breakpoints]);

  const pausedSnapshot = resolveScriptPauseSnapshot(debug, component?.name);
  const debugPausedAnywhere = isDebugPausedAnywhere(debug);
  const simActive = debug?.status === 'RUNNING' || debug?.status === 'PAUSED';
  const watchSnapshot = resolveScriptWatchSnapshot(debug, component?.name);

  const watchRows = useMemo(
    () => (watchSnapshot ? buildScriptWatchRows(watchSnapshot, inPortNames, outPortNames) : []),
    [watchSnapshot, inPortNames, outPortNames],
  );

  if (!component) {
    return (
      <div className="scope-empty-state" style={{ height: '100%' }}>
        <div className="empty-icon">💻</div>
        <h3>No Script Component Selected</h3>
        <p>Select a Function Block or Script component in the schematic editor.</p>
      </div>
    );
  }

  const persistConfig = (next: ControlBlockConfig) => {
    setLocalConfig(next);
    onSetParameter(component.name, BLOCK_CONFIG_PARAM_KEY, serializeControlBlockConfig(next));
  };

  const handleInCountChange = (val: number) => {
    const clamped = clampInputTerminalCount(val);
    setInCount(clamped);
    onSetParameter(component.name, 'anzXIN', clamped);
  };

  const handleOutCountChange = (val: number) => {
    const clamped = clampOutputTerminalCount(val);
    setOutCount(clamped);
    onSetParameter(component.name, 'anzYOUT', clamped);
  };

  const activeTaskIdx = activeCodeTab.startsWith('task:')
    ? parseInt(activeCodeTab.slice(5), 10)
    : -1;
  const activeTask =
    activeTaskIdx >= 0 && activeTaskIdx < localConfig.tasks.length
      ? localConfig.tasks[activeTaskIdx]
      : null;

  const editorValue =
    activeCodeTab === 'init'
      ? localInitCode
      : activeCodeTab === 'helpers'
        ? localStaticCode
        : activeTask
          ? activeTask.code
          : code;

  const handleEditorChange = (val: string) => {
    if (activeCodeTab === 'init') {
      setLocalInitCode(val);
    } else if (activeCodeTab === 'helpers') {
      setLocalStaticCode(val);
    } else if (activeTask) {
      const nextTasks = localConfig.tasks.map((t, i) =>
        i === activeTaskIdx ? { ...t, code: val } : t,
      );
      setLocalConfig({ ...localConfig, tasks: nextTasks });
    } else {
      setCode(val);
    }
  };

  const handleInsertToken = (token: string) => {
    handleEditorChange(editorValue ? `${editorValue}\n${token}` : token);
  };

  const handleAddTaskTab = () => {
    const existing = new Set(localConfig.tasks.map((t) => t.name));
    let n = localConfig.tasks.length + 1;
    let name = localConfig.tasks.length === 0 ? 'fast_loop' : `task_${n}`;
    while (existing.has(name)) {
      n++;
      name = `task_${n}`;
    }
    const seedCode = localConfig.tasks.length === 0 ? code : '';
    const nextTasks = [...localConfig.tasks, createDefaultTask(name, seedCode)];
    const nextCfg = { ...localConfig, tasks: nextTasks };
    persistConfig(nextCfg);
    setActiveCodeTab(`task:${nextTasks.length - 1}`);
  };

  const handleApply = () => {
    const batch: Record<string, number | string> = {
      sourceCode: code,
      staticVariables: localInitCode,
      staticCode: localStaticCode,
      anzXIN: inCount,
      anzYOUT: outCount,
      [BLOCK_CONFIG_PARAM_KEY]: serializeControlBlockConfig(localConfig),
    };
    if (onPatchParameters) {
      void onPatchParameters(component.name, batch);
    } else {
      for (const [k, v] of Object.entries(batch)) {
        onSetParameter(component.name, k, v);
      }
    }
    setIsSaved(true);
    setTimeout(() => setIsSaved(false), 2000);
  };

  const handleKeyDown = (e: React.KeyboardEvent) => {
    if ((e.ctrlKey || e.metaKey) && e.key === 's') {
      e.preventDefault();
      handleApply();
    }
  };

  return (
    <div className="script-view-tab-container" onKeyDown={handleKeyDown}>
      {/* Top Header Bar */}
      <div className="scope-tab-header script-tab-header">
        <div className="scope-tab-title-group">
          <div className="scope-badge-icon" style={{ fontSize: 18 }}>💻</div>
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <span className="scope-tab-title" style={{ fontSize: 15, fontWeight: 600 }}>
                {component.name}
              </span>
              <span className="workspace-tab-badge" style={{ fontSize: 11 }}>
                Function Block (Script)
              </span>
            </div>
            <div className="scope-tab-subtitle">
              {localConfig.tasks.length > 0
                ? `${localConfig.tasks.length} scheduled task${localConfig.tasks.length > 1 ? 's' : ''} (top-to-bottom priority)`
                : 'Executed at each discrete simulation step (dt)'}
            </div>
          </div>
        </div>

        <div className="script-tab-header-actions">
          <button
            type="button"
            className="script-ide-btn"
            onClick={() => setBindingsOpen(!bindingsOpen)}
          >
            {bindingsOpen ? 'Hide Bindings' : 'Show Bindings'}
          </button>
          <button
            type="button"
            className="script-ide-btn"
            onClick={() => setExportModalOpen(true)}
            title="Export single-header C/C++ SIL bridge (<block>_gecko.h + starter .c)"
          >
            Export to C (.h)
          </button>
          <button
            type="button"
            className="script-ide-btn"
            onClick={() => setSyntaxOpen(!syntaxOpen)}
          >
            {syntaxOpen ? 'Hide Cheat Sheet' : 'ℹ Cheat Sheet'}
          </button>
          <button
            type="button"
            className={`script-ide-btn primary ${isSaved ? 'saved' : ''}`}
            onClick={handleApply}
          >
            {isSaved ? '✓ Applied' : 'Apply Script (Ctrl+S)'}
          </button>
        </div>
      </div>

      {/* Main Workspace Pane: Split between Editor and Config/Watch Inspector */}
      <div className="script-tab-workspace">
        {/* Center: Task Tabs + Live Bindings Preamble + Full-height Code Editor */}
        <div className="script-tab-editor-pane">
          {/* Code Tabs: Init | Tasks... | + Task */}
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: 4,
              padding: '6px 10px',
              borderBottom: '1px solid var(--border-subtle, rgba(148,163,184,0.2))',
              flexWrap: 'wrap',
            }}
          >
            <button
              type="button"
              className={`script-ide-btn${activeCodeTab === 'init' ? ' primary' : ''}`}
              style={{ fontSize: 11, padding: '3px 10px' }}
              onClick={() => setActiveCodeTab('init')}
            >
              Init / State
            </button>
            <button
              type="button"
              className={`script-ide-btn${activeCodeTab === 'helpers' ? ' primary' : ''}`}
              style={{ fontSize: 11, padding: '3px 10px' }}
              onClick={() => setActiveCodeTab('helpers')}
              title="Shared helper functions & init code (staticCode) callable from any task"
            >
              Helpers
            </button>
            {localConfig.tasks.length === 0 ? (
              <button
                type="button"
                className={`script-ide-btn${activeCodeTab === 'legacy' ? ' primary' : ''}`}
                style={{ fontSize: 11, padding: '3px 10px' }}
                onClick={() => setActiveCodeTab('legacy')}
              >
                step (every dt)
              </button>
            ) : (
              localConfig.tasks.map((t, idx) => (
                <button
                  key={`${idx}-${t.name}`}
                  type="button"
                  className={`script-ide-btn${activeCodeTab === `task:${idx}` ? ' primary' : ''}`}
                  style={{ fontSize: 11, padding: '3px 10px', fontFamily: 'monospace' }}
                  onClick={() => setActiveCodeTab(`task:${idx}`)}
                >
                  #{idx + 1} {t.name}
                </button>
              ))
            )}
            <button
              type="button"
              className="script-ide-btn"
              style={{ fontSize: 11, padding: '3px 8px' }}
              onClick={handleAddTaskTab}
              title="Add a new periodic or PWM-triggered task tab"
            >
              + Task
            </button>
          </div>

          {compileError && (
            <div
              role="alert"
              style={{
                padding: '6px 12px',
                background: 'rgba(239, 68, 68, 0.14)',
                color: '#fca5a5',
                borderBottom: '1px solid rgba(239, 68, 68, 0.45)',
                fontSize: 12,
                fontFamily: 'monospace',
                whiteSpace: 'pre-wrap',
              }}
            >
              ⚠ Script compile error: {compileError}
            </div>
          )}

          {/* Collapsible Read-Only Live Bindings Preamble */}
          {bindingsOpen && (
            <div
              style={{
                padding: '6px 12px',
                background: 'var(--bg-secondary, var(--surface-sunken, rgba(148,163,184,0.12)))',
                color: 'var(--text-primary, inherit)',
                borderBottom: '1px solid var(--border-subtle, rgba(148,163,184,0.28))',
                fontSize: 11,
                fontFamily: 'monospace',
              }}
            >
              <pre style={{ margin: 0, whiteSpace: 'pre-wrap', opacity: 0.88, fontSize: 11, color: 'inherit' }}>
                {bindingsPreamble}
              </pre>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, marginTop: 6 }}>
                {inPortNames.map((n) => (
                  <button
                    key={`chip-in-${n}`}
                    type="button"
                    className="workspace-tab-badge"
                    style={{ cursor: 'pointer', fontSize: 10 }}
                    onClick={() => handleInsertToken(`in.${n}`)}
                    title={`Insert in.${n}`}
                  >
                    in.{n}
                  </button>
                ))}
                {outPortNames.map((n) => (
                  <button
                    key={`chip-out-${n}`}
                    type="button"
                    className="workspace-tab-badge"
                    style={{ cursor: 'pointer', fontSize: 10 }}
                    onClick={() => handleInsertToken(`out.${n}`)}
                    title={`Insert out.${n}`}
                  >
                    out.{n}
                  </button>
                ))}
                <button
                  type="button"
                  className="workspace-tab-badge"
                  style={{ cursor: 'pointer', fontSize: 10 }}
                  onClick={() => handleInsertToken('t')}
                >
                  t
                </button>
                <button
                  type="button"
                  className="workspace-tab-badge"
                  style={{ cursor: 'pointer', fontSize: 10 }}
                  onClick={() => handleInsertToken('dt')}
                >
                  dt
                </button>
              </div>
            </div>
          )}

          <div className="script-tab-editor-scroll">
            <ScriptCodeEditor
              value={editorValue}
              onChange={handleEditorChange}
              breakpoints={breakpoints}
              onToggleBreakpoint={(line) => debug?.onToggleBreakpoint(component.name, line)}
              pausedLine={pausedSnapshot?.line ?? null}
              height="100%"
              onBlur={handleApply}
            />
          </div>

          {/* Bottom Debugger Control Bar */}
          <div className="script-debug-bar script-tab-debug-bar">
            <div className="script-tab-debug-info">
              <span className="script-debug-breakpoint-hint">
                {breakpoints.length > 0
                  ? `⏺ ${breakpoints.length} breakpoint${breakpoints.length > 1 ? 's' : ''}`
                  : 'Click line numbers in gutter to toggle breakpoints'}
              </span>

              {pausedSnapshot && (
                <span className="script-debug-paused-info script-tab-paused-pill">
                  Paused at line {pausedSnapshot.line} · t ={' '}
                  {formatEngineeringValue(pausedSnapshot.time, 's')}
                </span>
              )}
            </div>

            <div className="script-debug-actions">
              <button
                type="button"
                className="script-debug-btn"
                onClick={debug?.onDebugResume}
                disabled={!debugPausedAnywhere}
              >
                ▶ Continue
              </button>
              <button
                type="button"
                className="script-debug-btn"
                onClick={debug?.onDebugStep}
                disabled={!debugPausedAnywhere}
              >
                ↳ Step Over
              </button>
            </div>
          </div>
        </div>

        {/* Right Panel: Terminal Counts, Pins & Aliases, Tasks, Cheat Sheet, Live Watch */}
        <div className="script-tab-side-panel">
          {syntaxOpen && (
            <div className="script-syntax-cheatsheet">
              <div className="script-cheatsheet-title">Syntax Reference:</div>
              <div><strong>Named I/O:</strong> <code>in.name</code>, <code>out.name</code></div>
              <div><strong>Legacy I/O:</strong> <code>xIN[0]</code>, <code>u1</code>, <code>yOUT[0]</code>, <code>y1</code></div>
              <div><strong>Timing:</strong> <code>t</code> (time), <code>dt</code> (task elapsed step)</div>
              <div><strong>Math:</strong> <code>sin, cos, sqrt, abs, pow, min, max, PI</code></div>
              <div><strong>Logic:</strong> <code>if (cond) &#123; ... &#125; else &#123; ... &#125;</code></div>
              <div className="script-cheatsheet-note">
                All tasks share persistent state variables declared in Init / State.
              </div>
            </div>
          )}

          {/* Unified Pins, Ports, Visual Pinout & Box Width */}
          <div className="sim-config-section">
            <div className="script-side-panel-title">🔌 Pins &amp; Ports</div>
            <ControlBlockPinsEditor
              component={component}
              inCount={inCount}
              outCount={outCount}
              config={localConfig}
              onChangeConfig={persistConfig}
              onInCountChange={handleInCountChange}
              onOutCountChange={handleOutCountChange}
              onInsertToken={handleInsertToken}
              onSetLabel={
                onSetLabel ? (name, side, idx, label) => onSetLabel(name, side, idx, label) : undefined
              }
            />
          </div>

          {/* Multi-Task Scheduler */}
          <div className="sim-config-section">
            <div className="script-side-panel-title">⏱ Periodic Tasks &amp; Triggers</div>
            <ControlBlockTasksEditor
              config={localConfig}
              inCount={inCount}
              inPortNames={inPortNames}
              allComponents={allComponents}
              availableSignals={availableSignals}
              selectedTaskIndex={activeTaskIdx}
              onSelectTask={(idx) => setActiveCodeTab(`task:${idx}`)}
              onChangeConfig={persistConfig}
            />
          </div>

          {/* Live Variable Watch Table */}
          <div className="sim-config-section script-tab-watch-section">
            <div className="script-watch-header">
              <span className="script-side-panel-title">🔬 Live Variable Watch</span>
              {simActive && (
                <span className="sim-status-badge running" style={{ fontSize: 10 }}>
                  Active
                </span>
              )}
            </div>

            {simActive && watchRows.length > 0 ? (
              <div className="script-watch-table script-tab-watch-table">
                {watchRows.map((row) => (
                  <div key={row.name} className="script-watch-row" title={row.hint}>
                    <span className="script-watch-name">{row.name}</span>
                    <span className="script-watch-value">{formatEngineeringValue(row.value)}</span>
                  </div>
                ))}
              </div>
            ) : (
              <div className="script-watch-empty script-tab-watch-empty">
                Run simulation to inspect variable values in real-time.
              </div>
            )}
          </div>
        </div>
      </div>

      {exportModalOpen && (
        <NativeCHeaderModal
          blockName={component.name}
          inputLabels={inPortNames}
          outputLabels={outPortNames}
          execMode={0}
          slowTaskMode={0}
          blockConfig={localConfig}
          onChangeConfig={persistConfig}
          circuitFilePath={circuitFilePath}
          onClose={() => setExportModalOpen(false)}
        />
      )}
    </div>
  );
}
