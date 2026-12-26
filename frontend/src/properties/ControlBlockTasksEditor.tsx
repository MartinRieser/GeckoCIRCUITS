/**
 * Shared drag-reorderable multi-task scheduler editor for Script and NativeC blocks.
 *
 * Top-to-bottom table order determines execution priority whenever multiple tasks
 * fire on the exact same simulation tick.
 */
import React, { useState } from 'react';
import type { EditorComponent } from '../model/types';
import {
  createDefaultTask,
  isPwmCarrierComponent,
  sanitizeIdentifierLower,
  type ControlBlockConfig,
  type EdgeMode,
  type PwmEventMode,
  type TaskConfig,
  type TriggerMode,
} from '../model/controlBlockConfig';

export interface ControlBlockTasksEditorProps {
  config: ControlBlockConfig;
  inCount: number;
  inPortNames: string[];
  allComponents?: EditorComponent[];
  availableSignals?: string[];
  /** Currently selected task name (used by Script IDE tabs). */
  selectedTaskIndex?: number;
  onSelectTask?: (index: number) => void;
  onChangeConfig: (next: ControlBlockConfig) => void;
}

const TRIGGER_LABELS: Record<TriggerMode, string> = {
  EVERY_STEP: 'Every Step (dt)',
  FIXED_FREQ: 'Fixed Frequency [Hz]',
  PIN_EDGE: 'Wired Pin Edge',
  SIGNAL_EDGE: 'Signal / Net Edge',
  PWM_EVENT: 'PWM Carrier Event',
  TASK_DIVIDER: 'Divider of Task',
};

export const ControlBlockTasksEditor: React.FC<ControlBlockTasksEditorProps> = ({
  config,
  inCount,
  inPortNames,
  allComponents = [],
  availableSignals = [],
  selectedTaskIndex,
  onSelectTask,
  onChangeConfig,
}) => {
  const [dragIdx, setDragIdx] = useState<number | null>(null);
  const pwmSources = allComponents.filter(isPwmCarrierComponent).map((c) => c.name);

  const updateTask = (index: number, patch: Partial<TaskConfig>) => {
    const tasks = config.tasks.map((t, i) => (i === index ? { ...t, ...patch } : t));
    onChangeConfig({ ...config, tasks });
  };

  const addTask = () => {
    const existing = new Set(config.tasks.map((t) => t.name));
    let idx = config.tasks.length + 1;
    let candidate = config.tasks.length === 0 ? 'fast_loop' : `task_${idx}`;
    while (existing.has(candidate)) {
      idx++;
      candidate = `task_${idx}`;
    }
    const nextTasks = [...config.tasks, createDefaultTask(candidate, '')];
    onChangeConfig({ ...config, tasks: nextTasks });
    onSelectTask?.(nextTasks.length - 1);
  };

  const removeTask = (index: number) => {
    const tasks = config.tasks.filter((_, i) => i !== index);
    onChangeConfig({ ...config, tasks });
  };

  const moveTask = (from: number, to: number) => {
    if (to < 0 || to >= config.tasks.length || from === to) return;
    const tasks = [...config.tasks];
    const [item] = tasks.splice(from, 1);
    tasks.splice(to, 0, item);
    onChangeConfig({ ...config, tasks });
    if (selectedTaskIndex === from) {
      onSelectTask?.(to);
    }
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span style={{ fontSize: 11, opacity: 0.75 }}>
          Top-to-bottom order = same-tick priority
        </span>
        <button
          type="button"
          className="script-ide-btn"
          style={{ padding: '2px 8px', fontSize: 11 }}
          onClick={addTask}
        >
          + Add Task
        </button>
      </div>

      {config.tasks.length === 0 && (
        <div style={{ fontSize: 11, opacity: 0.65, fontStyle: 'italic', padding: '6px 0' }}>
          No custom tasks configured (runs legacy single-step mode). Click <strong>+ Add Task</strong> to define periodic or PWM-triggered tasks.
        </div>
      )}

      {config.tasks.map((task, idx) => {
        const isSelected = selectedTaskIndex === idx;
        return (
          <div
            key={`${idx}-${task.name}`}
            draggable
            onDragStart={() => setDragIdx(idx)}
            onDragOver={(e) => e.preventDefault()}
            onDrop={() => {
              if (dragIdx !== null) moveTask(dragIdx, idx);
              setDragIdx(null);
            }}
            onDragEnd={() => setDragIdx(null)}
            style={{
              border: `1px solid ${isSelected ? 'var(--accent-primary, #38bdf8)' : 'rgba(148,163,184,0.28)'}`,
              borderRadius: 6,
              padding: 8,
              background: isSelected ? 'rgba(56,189,248,0.10)' : 'var(--bg-secondary, rgba(148,163,184,0.08))',
              display: 'flex',
              flexDirection: 'column',
              gap: 6,
            }}
          >
            {/* Header row: priority badge, name, reorder & delete */}
            <div style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
              <span
                title="Drag to reorder task priority"
                style={{ cursor: 'grab', fontSize: 11, opacity: 0.6, padding: '0 2px' }}
              >
                ⋮⋮
              </span>
              <span className="workspace-tab-badge" style={{ fontSize: 10 }}>
                #{idx + 1}
              </span>
              <input
                type="text"
                className="prop-input"
                style={{ flex: 1, fontSize: 11, padding: '2px 6px', fontFamily: 'monospace' }}
                value={task.name}
                onClick={() => onSelectTask?.(idx)}
                onChange={(e) =>
                  updateTask(idx, { name: sanitizeIdentifierLower(e.target.value, `task_${idx}`) })
                }
                title="Task identifier (also C callback name)"
              />
              <button
                type="button"
                className="script-ide-btn"
                style={{ padding: '1px 5px', fontSize: 10 }}
                disabled={idx === 0}
                onClick={() => moveTask(idx, idx - 1)}
                title="Move task earlier (higher priority)"
              >
                ↑
              </button>
              <button
                type="button"
                className="script-ide-btn"
                style={{ padding: '1px 5px', fontSize: 10 }}
                disabled={idx === config.tasks.length - 1}
                onClick={() => moveTask(idx, idx + 1)}
                title="Move task later (lower priority)"
              >
                ↓
              </button>
              <button
                type="button"
                className="script-ide-btn"
                style={{ padding: '1px 5px', fontSize: 10 }}
                onClick={() => removeTask(idx)}
                title="Delete task"
              >
                ✕
              </button>
            </div>

            {/* Trigger mode + pipeline delay */}
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 78px', gap: 4 }}>
              <select
                aria-label={`Trigger mode for ${task.name}`}
                className="prop-input"
                style={{ fontSize: 11, padding: '2px 6px' }}
                value={task.triggerMode}
                onChange={(e) => updateTask(idx, { triggerMode: e.target.value as TriggerMode })}
              >
                {(Object.keys(TRIGGER_LABELS) as TriggerMode[]).map((m) => (
                  <option key={m} value={m}>
                    {TRIGGER_LABELS[m]}
                  </option>
                ))}
              </select>
              <input
                type="number"
                className="prop-input"
                style={{ fontSize: 11, padding: '2px 6px' }}
                min={0}
                max={64}
                title="Shadow-register pipeline delay (ticks of this task)"
                placeholder="Delay"
                value={task.pipelineDelay}
                onChange={(e) =>
                  updateTask(idx, {
                    pipelineDelay: Math.max(0, Math.min(64, parseInt(e.target.value, 10) || 0)),
                  })
                }
              />
            </div>

            {/* Mode-specific trigger parameters */}
            {task.triggerMode === 'FIXED_FREQ' && (
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 4 }}>
                <input
                  type="number"
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 6px' }}
                  min={0}
                  step="any"
                  placeholder="Freq (Hz)"
                  title="Task execution frequency in Hz"
                  value={task.freqHz}
                  onChange={(e) => updateTask(idx, { freqHz: parseFloat(e.target.value) || 0 })}
                />
                <input
                  type="number"
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 6px' }}
                  min={0}
                  step="any"
                  placeholder="Phase offset (s)"
                  title="Initial time offset in seconds"
                  value={task.phaseOffsetSec}
                  onChange={(e) =>
                    updateTask(idx, { phaseOffsetSec: Math.max(0, parseFloat(e.target.value) || 0) })
                  }
                />
              </div>
            )}

            {task.triggerMode === 'PIN_EDGE' && (
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 56px 56px', gap: 4 }}>
                <select
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 4px' }}
                  title="Trigger input pin"
                  value={task.triggerPin}
                  onChange={(e) => updateTask(idx, { triggerPin: parseInt(e.target.value, 10) || 0 })}
                >
                  {Array.from({ length: Math.max(1, inCount) }, (_, p) => (
                    <option key={p} value={p}>
                      x{p}: {inPortNames[p] ?? `in${p}`}
                    </option>
                  ))}
                </select>
                <select
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 4px' }}
                  title="Edge polarity"
                  value={task.edgeMode}
                  onChange={(e) => updateTask(idx, { edgeMode: e.target.value as EdgeMode })}
                >
                  <option value="RISING">Rising</option>
                  <option value="FALLING">Falling</option>
                  <option value="BOTH">Both</option>
                </select>
                <input
                  type="number"
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 4px' }}
                  step="any"
                  title="Threshold"
                  value={task.threshold}
                  onChange={(e) => updateTask(idx, { threshold: parseFloat(e.target.value) || 0.5 })}
                />
                <input
                  type="number"
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 4px' }}
                  min={1}
                  title="Divider N"
                  value={task.divider}
                  onChange={(e) =>
                    updateTask(idx, { divider: Math.max(1, parseInt(e.target.value, 10) || 1) })
                  }
                />
              </div>
            )}

            {task.triggerMode === 'SIGNAL_EDGE' && (
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 80px 56px', gap: 4 }}>
                <input
                  type="text"
                  list={`sig-list-${idx}`}
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 6px' }}
                  placeholder="Signal / net name"
                  value={task.triggerSignal}
                  onChange={(e) => updateTask(idx, { triggerSignal: e.target.value })}
                />
                <datalist id={`sig-list-${idx}`}>
                  {availableSignals.map((s) => (
                    <option key={s} value={s} />
                  ))}
                </datalist>
                <select
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 4px' }}
                  value={task.edgeMode}
                  onChange={(e) => updateTask(idx, { edgeMode: e.target.value as EdgeMode })}
                >
                  <option value="RISING">Rising</option>
                  <option value="FALLING">Falling</option>
                  <option value="BOTH">Both</option>
                </select>
                <input
                  type="number"
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 4px' }}
                  min={1}
                  title="Divider N"
                  value={task.divider}
                  onChange={(e) =>
                    updateTask(idx, { divider: Math.max(1, parseInt(e.target.value, 10) || 1) })
                  }
                />
              </div>
            )}

            {task.triggerMode === 'PWM_EVENT' && (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 56px', gap: 4 }}>
                  <select
                    className="prop-input"
                    style={{ fontSize: 11, padding: '2px 4px' }}
                    title="Target PWM or periodic signal block"
                    value={task.pwmBlock}
                    onChange={(e) => updateTask(idx, { pwmBlock: e.target.value })}
                  >
                    <option value="">Select PWM…</option>
                    {pwmSources.map((name) => (
                      <option key={name} value={name}>
                        {name}
                      </option>
                    ))}
                    {task.pwmBlock && !pwmSources.includes(task.pwmBlock) && (
                      <option value={task.pwmBlock}>{task.pwmBlock}</option>
                    )}
                  </select>
                  <select
                    className="prop-input"
                    style={{ fontSize: 11, padding: '2px 4px' }}
                    title="Carrier event"
                    value={task.pwmEvent}
                    onChange={(e) => updateTask(idx, { pwmEvent: e.target.value as PwmEventMode })}
                  >
                    <option value="VALLEY">Valley (0.0)</option>
                    <option value="PEAK">Peak (0.5)</option>
                    <option value="VALLEY_PEAK">Valley &amp; Peak</option>
                    <option value="CUSTOM_PHASE">Custom Phase</option>
                  </select>
                  <input
                    type="number"
                    className="prop-input"
                    style={{ fontSize: 11, padding: '2px 4px' }}
                    min={1}
                    title="Divider N"
                    value={task.divider}
                    onChange={(e) =>
                      updateTask(idx, { divider: Math.max(1, parseInt(e.target.value, 10) || 1) })
                    }
                  />
                </div>
                {task.pwmEvent === 'CUSTOM_PHASE' && (
                  <input
                    type="number"
                    className="prop-input"
                    style={{ fontSize: 11, padding: '2px 6px' }}
                    min={0}
                    max={1}
                    step={0.05}
                    placeholder="Phase [0..1]"
                    value={task.pwmPhase}
                    onChange={(e) =>
                      updateTask(idx, {
                        pwmPhase: Math.max(0, Math.min(1, parseFloat(e.target.value) || 0)),
                      })
                    }
                  />
                )}
              </div>
            )}

            {task.triggerMode === 'TASK_DIVIDER' && (
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 72px', gap: 4 }}>
                <select
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 4px' }}
                  title="Parent task to divide"
                  value={task.parentTask}
                  onChange={(e) => updateTask(idx, { parentTask: e.target.value })}
                >
                  <option value="">Select parent…</option>
                  {config.tasks
                    .filter((_, i) => i !== idx)
                    .map((other) => (
                      <option key={other.name} value={other.name}>
                        {other.name}
                      </option>
                    ))}
                </select>
                <input
                  type="number"
                  className="prop-input"
                  style={{ fontSize: 11, padding: '2px 6px' }}
                  min={1}
                  title="Divider M"
                  placeholder="÷M"
                  value={task.divider}
                  onChange={(e) =>
                    updateTask(idx, { divider: Math.max(1, parseInt(e.target.value, 10) || 1) })
                  }
                />
              </div>
            )}
          </div>
        );
      })}
    </div>
  );
};
