/**
 * Shared Pin Naming & Layout table for Script and NativeC blocks.
 *
 * Each pin defaults to its schematic wire net label (`inputLabels` / `outputLabels`),
 * with an optional local `alias` override so multiple identical blocks can share
 * clean internal names (`in.i_a`, `out.d_u`) without shorting global wireless nets.
 * Output pins also carry an `immediate` checkbox to bypass per-task pipeline delay.
 */
import React from 'react';
import type { EditorComponent } from '../model/types';
import {
  cleanNetLabel,
  computeAutoBoxHalfWidth,
  getTriggeredInputPins,
  resolveDisplayPinLabel,
  type ControlBlockConfig,
  type PinConfig,
} from '../model/controlBlockConfig';

export interface ControlBlockPinsEditorProps {
  component: EditorComponent;
  inCount: number;
  outCount: number;
  config: ControlBlockConfig;
  onChangeConfig: (next: ControlBlockConfig) => void;
  onSetLabel?: (component: string, side: 'x' | 'y', index: number, label: string) => void;
}

function updatePinArray(
  current: PinConfig[],
  length: number,
  index: number,
  patch: Partial<PinConfig>,
): PinConfig[] {
  const next = Array.from({ length }, (_, i) => ({
    alias: current[i]?.alias ?? '',
    immediate: Boolean(current[i]?.immediate),
  }));
  if (index >= 0 && index < next.length) {
    next[index] = { ...next[index], ...patch };
  }
  return next;
}

export const ControlBlockPinsEditor: React.FC<ControlBlockPinsEditorProps> = ({
  component,
  inCount,
  outCount,
  config,
  onChangeConfig,
  onSetLabel,
}) => {
  const triggerPins = getTriggeredInputPins(config);

  const handleAutoWidth = () => {
    const inDisplay = Array.from({ length: inCount }, (_, i) =>
      resolveDisplayPinLabel(component.inputLabels, config.inputPins, i, 'in'),
    );
    const outDisplay = Array.from({ length: outCount }, (_, j) =>
      resolveDisplayPinLabel(component.outputLabels, config.outputPins, j, 'out'),
    );
    const autoW = computeAutoBoxHalfWidth(inDisplay, outDisplay);
    onChangeConfig({ ...config, boxHalfWidth: autoW });
  };

  const currentHalfW = config.boxHalfWidth >= 2 ? config.boxHalfWidth : 2;

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
      {/* Box Width Control */}
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
        <label className="prop-label" style={{ margin: 0, fontSize: 11 }}>
          Box Half-Width (grid):
        </label>
        <div style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
          <select
            aria-label="Box Half-Width"
            className="prop-input"
            style={{ width: 88, padding: '2px 6px', fontSize: 11 }}
            value={currentHalfW}
            onChange={(e) =>
              onChangeConfig({ ...config, boxHalfWidth: parseInt(e.target.value, 10) || 0 })
            }
          >
            <option value={2}>±2u (legacy)</option>
            <option value={3}>±3u (wide)</option>
            <option value={4}>±4u (extra)</option>
          </select>
          <button
            type="button"
            className="script-ide-btn"
            style={{ padding: '2px 8px', fontSize: 11 }}
            onClick={handleAutoWidth}
            title="Compute integer grid width to fit all pin names inside the block"
          >
            Auto-fit
          </button>
        </div>
      </div>

      {/* Input Pins */}
      {inCount > 0 && (
        <div>
          <div style={{ fontSize: 11, fontWeight: 600, opacity: 0.8, marginBottom: 4 }}>
            Inputs (read as <code>in.&lt;name&gt;</code>)
          </div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 5 }}>
            {Array.from({ length: inCount }, (_, idx) => {
              const netVal = cleanNetLabel(component.inputLabels?.[idx]);
              const aliasVal = config.inputPins[idx]?.alias ?? '';
              const isTrig = triggerPins.has(idx);
              return (
                <div
                  key={`in-${idx}`}
                  style={{ display: 'grid', gridTemplateColumns: '44px 1fr 1fr', gap: 4, alignItems: 'center' }}
                >
                  <span
                    className="workspace-tab-badge"
                    style={{ fontSize: 10, textAlign: 'center', justifyContent: 'center' }}
                    title={isTrig ? `Input ${idx} is used as a PIN_EDGE trigger` : `Input xIN[${idx}]`}
                  >
                    {isTrig ? `>x${idx}` : `x${idx}`}
                  </span>
                  <input
                    type="text"
                    className="prop-input"
                    style={{ fontSize: 11, padding: '3px 6px' }}
                    placeholder="Net label"
                    title="Schematic wire net label (connects wirelessly to matching nets)"
                    value={netVal}
                    onChange={(e) => onSetLabel?.(component.name, 'x', idx, e.target.value)}
                  />
                  <input
                    type="text"
                    className="prop-input"
                    style={{ fontSize: 11, padding: '3px 6px' }}
                    placeholder={netVal || `in${idx} (alias)`}
                    title="Optional local port alias (avoids shorting wireless nets across identical blocks)"
                    value={aliasVal}
                    onChange={(e) =>
                      onChangeConfig({
                        ...config,
                        inputPins: updatePinArray(config.inputPins, inCount, idx, {
                          alias: e.target.value,
                        }),
                      })
                    }
                  />
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* Output Pins */}
      <div>
        <div style={{ fontSize: 11, fontWeight: 600, opacity: 0.8, marginBottom: 4 }}>
          Outputs (write as <code>out.&lt;name&gt;</code>)
        </div>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 5 }}>
          {Array.from({ length: outCount }, (_, idx) => {
            const netVal = cleanNetLabel(component.outputLabels?.[idx]);
            const aliasVal = config.outputPins[idx]?.alias ?? '';
            const immVal = Boolean(config.outputPins[idx]?.immediate);
            return (
              <div
                key={`out-${idx}`}
                style={{
                  display: 'grid',
                  gridTemplateColumns: '44px 1fr 1fr auto',
                  gap: 4,
                  alignItems: 'center',
                }}
              >
                <span
                  className="workspace-tab-badge"
                  style={{ fontSize: 10, textAlign: 'center', justifyContent: 'center' }}
                  title={`Output yOUT[${idx}]`}
                >
                  y{idx}
                </span>
                <input
                  type="text"
                  className="prop-input"
                  style={{ fontSize: 11, padding: '3px 6px' }}
                  placeholder="Net label"
                  title="Schematic wire net label (connects wirelessly to matching nets)"
                  value={netVal}
                  onChange={(e) => onSetLabel?.(component.name, 'y', idx, e.target.value)}
                />
                <input
                  type="text"
                  className="prop-input"
                  style={{ fontSize: 11, padding: '3px 6px' }}
                  placeholder={netVal || `out${idx} (alias)`}
                  title="Optional local port alias"
                  value={aliasVal}
                  onChange={(e) =>
                    onChangeConfig({
                      ...config,
                      outputPins: updatePinArray(config.outputPins, outCount, idx, {
                        alias: e.target.value,
                      }),
                    })
                  }
                />
                <label
                  title="Immediate: bypass per-task shadow-register pipeline delay on this output"
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: 3,
                    fontSize: 10,
                    cursor: 'pointer',
                    whiteSpace: 'nowrap',
                  }}
                >
                  <input
                    type="checkbox"
                    checked={immVal}
                    onChange={(e) =>
                      onChangeConfig({
                        ...config,
                        outputPins: updatePinArray(config.outputPins, outCount, idx, {
                          immediate: e.target.checked,
                        }),
                      })
                    }
                  />
                  Imm
                </label>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
};
