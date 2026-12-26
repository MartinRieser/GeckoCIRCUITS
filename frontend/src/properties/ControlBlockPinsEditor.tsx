/**
 * Shared Pin Naming, Count, & Visual Pinout editor for Script and NativeC blocks.
 *
 * Shows a live mini-schematic preview of the block (with `x0..` / `y0..` indices
 * and resolved labels) synced with the pin list below. Each pin presents a single
 * primary Port / Net Name field (which sets the schematic wireless net label and
 * drives `in.<name>` / `out.<name>`), with an opt-in local Alias override row so
 * the common case never displays duplicate boxes.
 */
import React, { useEffect, useId, useRef, useState } from 'react';
import type { EditorComponent } from '../model/types';
import { ControlComponentType, SCRIPT_TERMINAL_LIMIT } from '../model/constants';
import {
  buildTimingBadge,
  cleanNetLabel,
  computeAutoBoxHalfWidth,
  getTriggeredInputPins,
  resolveDisplayPinLabel,
  resolvePortNames,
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
  onInCountChange?: (nextCount: number) => void;
  onOutCountChange?: (nextCount: number) => void;
  /** Optional callback to insert `in.<name>` / `out.<name>` into the active code editor. */
  onInsertToken?: (token: string) => void;
  /** Compact mode for the schematic PropertiesPanel sidebar (hides the redundant mini-schematic preview). */
  compact?: boolean;
}

type PinKey = `x:${number}` | `y:${number}`;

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

function swapPinConfigs(
  current: PinConfig[],
  length: number,
  fromIdx: number,
  toIdx: number,
): PinConfig[] {
  const next = Array.from({ length }, (_, i) => ({
    alias: current[i]?.alias ?? '',
    immediate: Boolean(current[i]?.immediate),
  }));
  if (fromIdx >= 0 && fromIdx < next.length && toIdx >= 0 && toIdx < next.length) {
    const tmp = next[fromIdx];
    next[fromIdx] = next[toIdx];
    next[toIdx] = tmp;
  }
  return next;
}

function truncatePreviewLabel(raw: string, maxChars: number): string {
  if (raw.length <= maxChars) return raw;
  return `${raw.slice(0, Math.max(1, maxChars - 1))}…`;
}

interface TerminalCountStepperProps {
  id: string;
  ariaLabel: string;
  decLabel: string;
  incLabel: string;
  decTitle: string;
  incTitle: string;
  value: number;
  min: number;
  max: number;
  onCommit: (next: number) => void;
}

/** Numeric stepper with local draft string so clearing the field to retype does not snap mid-edit. */
const TerminalCountStepper: React.FC<TerminalCountStepperProps> = ({
  id,
  ariaLabel,
  decLabel,
  incLabel,
  decTitle,
  incTitle,
  value,
  min,
  max,
  onCommit,
}) => {
  const [draft, setDraft] = useState(String(value));

  useEffect(() => {
    setDraft(String(value));
  }, [value]);

  const commitDraft = () => {
    const parsed = parseInt(draft, 10);
    if (isNaN(parsed)) {
      setDraft(String(value));
      return;
    }
    const clamped = Math.max(min, Math.min(max, parsed));
    setDraft(String(clamped));
    if (clamped !== value) {
      onCommit(clamped);
    }
  };

  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 3 }}>
      <button
        type="button"
        className="script-ide-btn"
        style={{ padding: '0 6px', fontSize: 11, lineHeight: '18px' }}
        disabled={value <= min}
        onClick={() => onCommit(Math.max(min, value - 1))}
        title={decTitle}
        aria-label={decLabel}
      >
        −
      </button>
      <input
        id={id}
        aria-label={ariaLabel}
        type="number"
        min={min}
        max={max}
        className="prop-input"
        style={{ width: 42, padding: '1px 4px', fontSize: 11, textAlign: 'center', flex: 'none' }}
        value={draft}
        onChange={(e) => {
          const nextRaw = e.target.value;
          setDraft(nextRaw);
          if (nextRaw.trim() === '') return;
          const parsed = parseInt(nextRaw, 10);
          if (!isNaN(parsed)) {
            onCommit(Math.max(min, Math.min(max, parsed)));
          }
        }}
        onBlur={commitDraft}
        onKeyDown={(e) => {
          if (e.key === 'Enter') {
            commitDraft();
          }
        }}
      />
      <button
        type="button"
        className="script-ide-btn"
        style={{ padding: '0 6px', fontSize: 11, lineHeight: '18px' }}
        disabled={value >= max}
        onClick={() => onCommit(Math.min(max, value + 1))}
        title={incTitle}
        aria-label={incLabel}
      >
        +
      </button>
    </div>
  );
};

interface PinRowProps {
  side: 'x' | 'y';
  index: number;
  totalCount: number;
  netVal: string;
  rawAlias: string;
  resolvedName: string;
  isTrig?: boolean;
  immVal?: boolean;
  isHighlighted: boolean;
  isAliasExpanded: boolean | undefined;
  inputRef: (el: HTMLInputElement | null) => void;
  onActivate: () => void;
  onDeactivate: () => void;
  onFocusInput: () => void;
  onChangeNet: (nextNet: string) => void;
  onChangeAlias: (nextAlias: string) => void;
  onClearAlias: () => void;
  onToggleAlias: (currentlyVisible: boolean) => void;
  onToggleImmediate?: () => void;
  onMove?: (direction: -1 | 1) => void;
  onInsertToken?: () => void;
}

const PinRow: React.FC<PinRowProps> = ({
  side,
  index,
  totalCount,
  netVal,
  rawAlias,
  resolvedName,
  isTrig = false,
  immVal = false,
  isHighlighted,
  isAliasExpanded,
  inputRef,
  onActivate,
  onDeactivate,
  onFocusInput,
  onChangeNet,
  onChangeAlias,
  onClearAlias,
  onToggleAlias,
  onToggleImmediate,
  onMove,
  onInsertToken,
}) => {
  const isInput = side === 'x';
  const codePrefix = isInput ? 'in' : 'out';
  const hasDistinctAlias = Boolean(rawAlias.trim() && rawAlias.trim() !== netVal);
  const showAliasRow = isAliasExpanded ?? hasDistinctAlias;
  const showReorder = Boolean(onMove && totalCount > 1);

  return (
    <div
      onMouseEnter={onActivate}
      onMouseLeave={onDeactivate}
      style={{
        display: 'flex',
        flexDirection: 'column',
        gap: 3,
        padding: '2px',
        borderRadius: 4,
        background: isHighlighted ? 'rgba(56, 189, 248, 0.08)' : 'transparent',
      }}
    >
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: '36px minmax(0, 1fr) auto',
          gap: 5,
          alignItems: 'center',
        }}
      >
        <span
          className="workspace-tab-badge"
          style={{
            fontSize: 10,
            textAlign: 'center',
            justifyContent: 'center',
            cursor: 'pointer',
            borderColor: isHighlighted ? '#38bdf8' : undefined,
            color: isHighlighted ? '#38bdf8' : undefined,
          }}
          title={
            isInput
              ? isTrig
                ? `Input ${index} is a PIN_EDGE trigger (xIN[${index}])`
                : `Input xIN[${index}]`
              : `Output yOUT[${index}]`
          }
          onClick={onFocusInput}
        >
          {isTrig ? `>${side}${index}` : `${side}${index}`}
        </span>
        <input
          ref={inputRef}
          type="text"
          className="prop-input"
          style={{ fontSize: 11, padding: '3px 6px', minWidth: 0, width: '100%' }}
          placeholder={`${side}${index} (net & port name)`}
          title={`Schematic wire net label — also used as ${codePrefix}.<name> in code unless a local alias is set`}
          value={netVal}
          onFocus={onActivate}
          onBlur={onDeactivate}
          onChange={(e) => onChangeNet(e.target.value)}
        />
        <div style={{ display: 'flex', alignItems: 'center', gap: 2 }}>
          {showReorder && (
            <>
              <button
                type="button"
                className="script-ide-btn"
                style={{ padding: '2px 4px', fontSize: 9.5, opacity: index === 0 ? 0.3 : 0.7 }}
                disabled={index === 0}
                onClick={() => onMove?.(-1)}
                title={`Move ${side}${index} up`}
                aria-label={`Move ${side}${index} up`}
              >
                ↑
              </button>
              <button
                type="button"
                className="script-ide-btn"
                style={{
                  padding: '2px 4px',
                  fontSize: 9.5,
                  opacity: index >= totalCount - 1 ? 0.3 : 0.7,
                }}
                disabled={index >= totalCount - 1}
                onClick={() => onMove?.(1)}
                title={`Move ${side}${index} down`}
                aria-label={`Move ${side}${index} down`}
              >
                ↓
              </button>
            </>
          )}
          {onInsertToken && (
            <button
              type="button"
              className="script-ide-btn"
              style={{ padding: '2px 4px', fontSize: 10, opacity: 0.75 }}
              onClick={onInsertToken}
              title={`Insert ${codePrefix}.${resolvedName} into script`}
              aria-label={`Insert ${codePrefix}.${resolvedName}`}
            >
              ↵
            </button>
          )}
          <button
            type="button"
            className="script-ide-btn"
            style={{
              padding: '2px 5px',
              fontSize: 10,
              opacity: showAliasRow ? 1 : 0.65,
              borderColor: hasDistinctAlias ? 'var(--accent)' : undefined,
              color: hasDistinctAlias ? 'var(--accent)' : undefined,
            }}
            onClick={() => onToggleAlias(showAliasRow)}
            aria-label={`Toggle local alias for ${side}${index}`}
            title={
              hasDistinctAlias
                ? `Aliased in code as ${codePrefix}.${resolvedName} (click to ${showAliasRow ? 'collapse' : 'edit'})`
                : showAliasRow
                  ? 'Hide local code alias field'
                  : 'Set a separate local code alias without renaming the schematic net'
            }
          >
            as
          </button>
          {!isInput && onToggleImmediate && (
            <button
              type="button"
              className="script-ide-btn"
              aria-pressed={immVal}
              aria-label={`Toggle immediate output for ${side}${index}`}
              style={{
                padding: '2px 5px',
                fontSize: 10,
                opacity: immVal ? 1 : 0.55,
                borderColor: immVal ? '#f59e0b' : undefined,
                color: immVal ? '#f59e0b' : undefined,
              }}
              onClick={onToggleImmediate}
              title="Immediate: bypass per-task shadow-register pipeline delay on this output"
            >
              ⚡
            </button>
          )}
        </div>
      </div>

      {showAliasRow && (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: '36px minmax(0, 1fr) auto',
            gap: 5,
            alignItems: 'center',
          }}
        >
          <span
            style={{
              fontSize: 9.5,
              opacity: 0.65,
              textAlign: 'right',
              fontFamily: 'var(--font-mono)',
            }}
          >
            ↳ {codePrefix}.
          </span>
          <input
            type="text"
            className="prop-input"
            style={{ fontSize: 10.5, padding: '2px 6px', minWidth: 0, width: '100%' }}
            placeholder={netVal ? `${netVal} (same as net)` : `${codePrefix}${index}`}
            title="Local code alias overriding the net name inside this block only"
            value={rawAlias}
            onFocus={onActivate}
            onBlur={onDeactivate}
            onChange={(e) => onChangeAlias(e.target.value)}
          />
          <button
            type="button"
            className="script-ide-btn"
            style={{ padding: '1px 5px', fontSize: 10 }}
            title="Clear alias and use schematic net name"
            onClick={onClearAlias}
          >
            ×
          </button>
        </div>
      )}
    </div>
  );
};

export const ControlBlockPinsEditor: React.FC<ControlBlockPinsEditorProps> = ({
  component,
  inCount,
  outCount,
  config,
  onChangeConfig,
  onSetLabel,
  onInCountChange,
  onOutCountChange,
  onInsertToken,
  compact = false,
}) => {
  const triggerPins = getTriggeredInputPins(config);
  const baseId = useId();
  const [activePin, setActivePin] = useState<PinKey | null>(null);
  const [expandedAliases, setExpandedAliases] = useState<Record<string, boolean>>({});
  const inputRefs = useRef<Record<string, HTMLInputElement | null>>({});

  const inResolved = resolvePortNames(component.inputLabels, config.inputPins, inCount, 'in');
  const outResolved = resolvePortNames(component.outputLabels, config.outputPins, outCount, 'out');
  const timingBadge = buildTimingBadge(config);
  const blockBadge =
    component.type === ControlComponentType.NATIVE_C
      ? 'C/C++'
      : component.type === ControlComponentType.LEGACY_JAVA_FUNCTION
        ? 'Java'
        : 'f(x)';

  const handleAutoWidth = () => {
    const inDisplay = Array.from({ length: inCount }, (_, i) =>
      resolveDisplayPinLabel(component.inputLabels, config.inputPins, i, 'x'),
    );
    const outDisplay = Array.from({ length: outCount }, (_, j) =>
      resolveDisplayPinLabel(component.outputLabels, config.outputPins, j, 'y'),
    );
    const autoW = computeAutoBoxHalfWidth(inDisplay, outDisplay);
    onChangeConfig({ ...config, boxHalfWidth: autoW });
  };

  const toggleAliasRow = (key: PinKey, currentlyVisible: boolean) => {
    setExpandedAliases((prev) => ({ ...prev, [key]: !currentlyVisible }));
  };

  const handleMovePin = (side: 'x' | 'y', fromIdx: number, direction: -1 | 1) => {
    if (!onSetLabel) return;
    const count = side === 'x' ? inCount : outCount;
    const toIdx = fromIdx + direction;
    if (toIdx < 0 || toIdx >= count) return;

    // 1. Swap raw schematic wire net labels without normalizing leading `/` or sentinels
    const labels = side === 'x' ? component.inputLabels : component.outputLabels;
    const fromRaw = labels?.[fromIdx] ?? '';
    const toRaw = labels?.[toIdx] ?? '';
    onSetLabel(component.name, side, fromIdx, toRaw);
    onSetLabel(component.name, side, toIdx, fromRaw);

    // 2. Swap per-pin config (alias, immediate) and remap PIN_EDGE task triggerPin for inputs
    if (side === 'x') {
      const nextTasks = config.tasks.map((task) => {
        if (task.triggerMode !== 'PIN_EDGE') return task;
        if (task.triggerPin === fromIdx) return { ...task, triggerPin: toIdx };
        if (task.triggerPin === toIdx) return { ...task, triggerPin: fromIdx };
        return task;
      });
      onChangeConfig({
        ...config,
        inputPins: swapPinConfigs(config.inputPins, inCount, fromIdx, toIdx),
        tasks: nextTasks,
      });
    } else {
      onChangeConfig({
        ...config,
        outputPins: swapPinConfigs(config.outputPins, outCount, fromIdx, toIdx),
      });
    }

    // 3. Keep any open alias editor state aligned with the moved pin
    const fromKey: PinKey = `${side}:${fromIdx}`;
    const toKey: PinKey = `${side}:${toIdx}`;
    setExpandedAliases((prev) => {
      const next = { ...prev };
      const tmp = next[fromKey];
      next[fromKey] = next[toKey];
      next[toKey] = tmp;
      return next;
    });
    setActivePin(toKey);
  };

  const focusPinInput = (key: PinKey) => {
    setActivePin(key);
    const el = inputRefs.current[key];
    if (el) {
      el.focus();
      el.select();
    }
  };

  const currentHalfW = config.boxHalfWidth >= 2 ? config.boxHalfWidth : 2;

  // Mini schematic pinout preview geometry
  const maxPins = Math.max(inCount, outCount, 1);
  const rowH = 17;
  const headerH = 20;
  const padTop = 8;
  const padBottom = 8;
  const boxH = headerH + maxPins * rowH + 8;
  const svgH = padTop + boxH + padBottom;
  const svgW = 264;
  const boxW = currentHalfW <= 2 ? 140 : currentHalfW === 3 ? 164 : 184;
  const boxX = (svgW - boxW) / 2;
  const boxY = padTop;
  const leadLen = 14;
  const maxPreviewChars = currentHalfW <= 2 ? 7 : currentHalfW === 3 ? 9 : 11;
  const maxHeaderChars = currentHalfW <= 2 ? 20 : currentHalfW === 3 ? 24 : 28;
  const rawHeaderText = timingBadge
    ? `${blockBadge} · ${timingBadge}`
    : `${blockBadge} (${component.name})`;
  const previewHeaderText = truncatePreviewLabel(rawHeaderText, maxHeaderChars);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
      {/* Live Mini-Schematic Pinout Preview (SVG hidden in compact sidebar mode; width controls remain accessible) */}
      <div
        className="pinout-preview-card"
        style={{
          background: 'rgba(15, 23, 42, 0.55)',
          border: '1px solid var(--border)',
          borderRadius: 6,
          padding: compact ? '4px 6px' : '6px 6px 4px',
        }}
      >
        {!compact && (
          <svg
            width="100%"
            viewBox={`0 0 ${svgW} ${svgH}`}
            style={{ display: 'block', maxHeight: 190 }}
            aria-label="Block pinout preview"
          >
          {/* Chassis */}
          <rect
            x={boxX}
            y={boxY}
            width={boxW}
            height={boxH}
            rx={4}
            fill="rgba(74, 222, 128, 0.08)"
            stroke="#4ade80"
            strokeWidth={1.3}
          />
          {/* Header divider */}
          <line
            x1={boxX}
            y1={boxY + headerH}
            x2={boxX + boxW}
            y2={boxY + headerH}
            stroke="#4ade80"
            strokeOpacity={0.4}
            strokeWidth={1}
          />
          {/* Header title */}
          <text
            x={svgW / 2}
            y={boxY + headerH / 2 + 1}
            textAnchor="middle"
            dominantBaseline="middle"
            fontSize={9.5}
            fontFamily="monospace"
            fontWeight="bold"
            fill="#4ade80"
          >
            <title>{rawHeaderText}</title>
            {previewHeaderText}
          </text>

          {/* Input pins (left) */}
          {Array.from({ length: inCount }, (_, idx) => {
            const key: PinKey = `x:${idx}`;
            const y = boxY + headerH + 11 + idx * rowH;
            const isHighlighted = activePin === key;
            const isTrig = triggerPins.has(idx);
            const resolvedLabel = truncatePreviewLabel(
              resolveDisplayPinLabel(component.inputLabels, config.inputPins, idx, 'x'),
              maxPreviewChars,
            );
            return (
              <g
                key={key}
                role="button"
                tabIndex={0}
                aria-label={`Edit input pin x${idx} (${inResolved[idx]})`}
                style={{ cursor: 'pointer', outline: 'none' }}
                onMouseEnter={() => setActivePin(key)}
                onMouseLeave={() => setActivePin((cur) => (cur === key ? null : cur))}
                onFocus={() => setActivePin(key)}
                onBlur={() => setActivePin((cur) => (cur === key ? null : cur))}
                onClick={(e) => {
                  if (e.shiftKey && onInsertToken) {
                    onInsertToken(`in.${inResolved[idx]}`);
                  } else {
                    focusPinInput(key);
                  }
                }}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    if (e.shiftKey && onInsertToken) {
                      onInsertToken(`in.${inResolved[idx]}`);
                    } else {
                      focusPinInput(key);
                    }
                  }
                }}
              >
                <title>
                  {onInsertToken
                    ? `x${idx} → in.${inResolved[idx]} (click to edit · Shift+click to insert)`
                    : `x${idx} → in.${inResolved[idx]} (click to edit)`}
                </title>
                <rect x={4} y={y - 8} width={svgW / 2 - 6} height={16} fill="transparent" />
                {isHighlighted && (
                  <rect
                    x={boxX - leadLen - 24}
                    y={y - 7.5}
                    width={leadLen + 24 + boxW / 2 - 2}
                    height={15}
                    rx={3}
                    fill="rgba(56, 189, 248, 0.18)"
                    stroke="rgba(56, 189, 248, 0.55)"
                    strokeWidth={0.8}
                  />
                )}
                <line
                  x1={boxX - leadLen}
                  y1={y}
                  x2={boxX}
                  y2={y}
                  stroke={isHighlighted ? '#38bdf8' : '#4ade80'}
                  strokeWidth={isHighlighted ? 2 : 1.3}
                />
                <circle
                  cx={boxX - leadLen}
                  cy={y}
                  r={isHighlighted ? 2.8 : 2}
                  fill={isHighlighted ? '#38bdf8' : '#4ade80'}
                />
                <text
                  x={boxX - leadLen - 5}
                  y={y + 0.5}
                  textAnchor="end"
                  dominantBaseline="middle"
                  fontSize={9}
                  fontFamily="monospace"
                  fontWeight={isHighlighted ? 'bold' : 'normal'}
                  fill={isHighlighted ? '#38bdf8' : '#94a3b8'}
                >
                  {isTrig ? `>x${idx}` : `x${idx}`}
                </text>
                {isTrig && (
                  <polyline
                    points={`${boxX},${y - 3.5} ${boxX + 4.5},${y} ${boxX},${y + 3.5}`}
                    fill="none"
                    stroke={isHighlighted ? '#38bdf8' : '#4ade80'}
                    strokeWidth={1.2}
                  />
                )}
                <text
                  x={boxX + (isTrig ? 7 : 5)}
                  y={y + 0.5}
                  textAnchor="start"
                  dominantBaseline="middle"
                  fontSize={9}
                  fontFamily="monospace"
                  fill={isHighlighted ? '#e0f2fe' : '#86efac'}
                >
                  {resolvedLabel}
                </text>
              </g>
            );
          })}

          {/* Output pins (right) */}
          {Array.from({ length: outCount }, (_, idx) => {
            const key: PinKey = `y:${idx}`;
            const y = boxY + headerH + 11 + idx * rowH;
            const isHighlighted = activePin === key;
            const immVal = Boolean(config.outputPins[idx]?.immediate);
            const display = truncatePreviewLabel(
              resolveDisplayPinLabel(component.outputLabels, config.outputPins, idx, 'y'),
              maxPreviewChars,
            );
            return (
              <g
                key={key}
                role="button"
                tabIndex={0}
                aria-label={`Edit output pin y${idx} (${outResolved[idx]})`}
                style={{ cursor: 'pointer', outline: 'none' }}
                onMouseEnter={() => setActivePin(key)}
                onMouseLeave={() => setActivePin((cur) => (cur === key ? null : cur))}
                onFocus={() => setActivePin(key)}
                onBlur={() => setActivePin((cur) => (cur === key ? null : cur))}
                onClick={(e) => {
                  if (e.shiftKey && onInsertToken) {
                    onInsertToken(`out.${outResolved[idx]}`);
                  } else {
                    focusPinInput(key);
                  }
                }}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    if (e.shiftKey && onInsertToken) {
                      onInsertToken(`out.${outResolved[idx]}`);
                    } else {
                      focusPinInput(key);
                    }
                  }
                }}
              >
                <title>
                  {onInsertToken
                    ? `y${idx} → out.${outResolved[idx]}${immVal ? ' (immediate)' : ''} (click to edit · Shift+click to insert)`
                    : `y${idx} → out.${outResolved[idx]}${immVal ? ' (immediate)' : ''} (click to edit)`}
                </title>
                <rect x={svgW / 2 + 2} y={y - 8} width={svgW / 2 - 6} height={16} fill="transparent" />
                {isHighlighted && (
                  <rect
                    x={svgW / 2 + 2}
                    y={y - 7.5}
                    width={leadLen + 24 + boxW / 2 - 2}
                    height={15}
                    rx={3}
                    fill="rgba(56, 189, 248, 0.18)"
                    stroke="rgba(56, 189, 248, 0.55)"
                    strokeWidth={0.8}
                  />
                )}
                <line
                  x1={boxX + boxW}
                  y1={y}
                  x2={boxX + boxW + leadLen}
                  y2={y}
                  stroke={isHighlighted ? '#38bdf8' : '#4ade80'}
                  strokeWidth={isHighlighted ? 2 : 1.3}
                />
                <circle
                  cx={boxX + boxW + leadLen}
                  cy={y}
                  r={isHighlighted ? 2.8 : 2}
                  fill={isHighlighted ? '#38bdf8' : '#4ade80'}
                />
                <text
                  x={boxX + boxW + leadLen + 5}
                  y={y + 0.5}
                  textAnchor="start"
                  dominantBaseline="middle"
                  fontSize={9}
                  fontFamily="monospace"
                  fontWeight={isHighlighted ? 'bold' : 'normal'}
                  fill={isHighlighted ? '#38bdf8' : '#94a3b8'}
                >
                  y{idx}
                </text>
                <text
                  x={boxX + boxW - 5}
                  y={y + 0.5}
                  textAnchor="end"
                  dominantBaseline="middle"
                  fontSize={9}
                  fontFamily="monospace"
                  fill={isHighlighted ? '#e0f2fe' : '#86efac'}
                >
                  {immVal ? `⚡${display}` : display}
                </text>
              </g>
            );
          })}
        </svg>

        )}

        {/* Compact Box Width Control */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 6,
            paddingTop: compact ? 0 : 4,
            marginTop: compact ? 0 : 2,
            borderTop: compact ? 'none' : '1px solid rgba(148, 163, 184, 0.12)',
          }}
        >
          <span style={{ fontSize: 10, opacity: 0.72 }}>Schematic Width</span>
          <div style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
            <select
              aria-label="Box Half-Width"
              className="prop-input"
              style={{ width: 92, padding: '1px 5px', fontSize: 10.5 }}
              value={currentHalfW}
              onChange={(e) =>
                onChangeConfig({ ...config, boxHalfWidth: parseInt(e.target.value, 10) || 0 })
              }
            >
              <option value={2}>±2u (compact)</option>
              <option value={3}>±3u (wide)</option>
              <option value={4}>±4u (extra)</option>
            </select>
            <button
              type="button"
              className="script-ide-btn"
              style={{ padding: '1px 7px', fontSize: 10.5 }}
              onClick={handleAutoWidth}
              title="Compute integer grid width to fit all pin names inside the block"
            >
              Auto-fit
            </button>
          </div>
        </div>
      </div>

      {/* Input Pins */}
      <div>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 6,
            marginBottom: 4,
          }}
        >
          <div style={{ fontSize: 11, fontWeight: 600, opacity: 0.88 }}>
            Inputs <span style={{ fontWeight: 400, opacity: 0.7 }}>(<code>in.&lt;name&gt;</code>)</span>
          </div>
          {onInCountChange && (
            <TerminalCountStepper
              id={`${baseId}-in-terminals`}
              ariaLabel="Input Terminals"
              decLabel="Remove input pin"
              incLabel="Add input pin"
              decTitle="Remove last input terminal"
              incTitle="Add input terminal"
              value={inCount}
              min={0}
              max={SCRIPT_TERMINAL_LIMIT}
              onCommit={onInCountChange}
            />
          )}
        </div>

        {inCount > 0 && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
            <div
              style={{
                display: 'grid',
                gridTemplateColumns: '36px minmax(0, 1fr) auto',
                gap: 5,
                fontSize: 9.5,
                opacity: 0.55,
                padding: '0 2px',
              }}
            >
              <span>Pin</span>
              <span>Port / Net Name</span>
              <span>Actions</span>
            </div>
            {Array.from({ length: inCount }, (_, idx) => {
              const key: PinKey = `x:${idx}`;
              const netVal = cleanNetLabel(component.inputLabels?.[idx]);
              const rawAlias = config.inputPins[idx]?.alias ?? '';
              return (
                <PinRow
                  key={`in-${idx}`}
                  side="x"
                  index={idx}
                  totalCount={inCount}
                  netVal={netVal}
                  rawAlias={rawAlias}
                  resolvedName={inResolved[idx] ?? `in${idx}`}
                  isTrig={triggerPins.has(idx)}
                  isHighlighted={activePin === key}
                  isAliasExpanded={expandedAliases[key]}
                  inputRef={(el) => {
                    inputRefs.current[key] = el;
                  }}
                  onActivate={() => setActivePin(key)}
                  onDeactivate={() => setActivePin((cur) => (cur === key ? null : cur))}
                  onFocusInput={() => focusPinInput(key)}
                  onChangeNet={(nextNet) => onSetLabel?.(component.name, 'x', idx, nextNet)}
                  onChangeAlias={(nextAlias) =>
                    onChangeConfig({
                      ...config,
                      inputPins: updatePinArray(config.inputPins, inCount, idx, { alias: nextAlias }),
                    })
                  }
                  onClearAlias={() => {
                    onChangeConfig({
                      ...config,
                      inputPins: updatePinArray(config.inputPins, inCount, idx, { alias: '' }),
                    });
                    setExpandedAliases((prev) => ({ ...prev, [key]: false }));
                  }}
                  onToggleAlias={(currentlyVisible) => toggleAliasRow(key, currentlyVisible)}
                  onMove={onSetLabel ? (dir) => handleMovePin('x', idx, dir) : undefined}
                  onInsertToken={
                    onInsertToken
                      ? () => onInsertToken(`in.${inResolved[idx] ?? `in${idx}`}`)
                      : undefined
                  }
                />
              );
            })}
          </div>
        )}
      </div>

      {/* Output Pins */}
      <div>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 6,
            marginBottom: 4,
          }}
        >
          <div style={{ fontSize: 11, fontWeight: 600, opacity: 0.88 }}>
            Outputs <span style={{ fontWeight: 400, opacity: 0.7 }}>(<code>out.&lt;name&gt;</code>)</span>
          </div>
          {onOutCountChange && (
            <TerminalCountStepper
              id={`${baseId}-out-terminals`}
              ariaLabel="Output Terminals"
              decLabel="Remove output pin"
              incLabel="Add output pin"
              decTitle="Remove last output terminal"
              incTitle="Add output terminal"
              value={outCount}
              min={1}
              max={SCRIPT_TERMINAL_LIMIT}
              onCommit={onOutCountChange}
            />
          )}
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: '36px minmax(0, 1fr) auto',
              gap: 5,
              fontSize: 9.5,
              opacity: 0.55,
              padding: '0 2px',
            }}
          >
            <span>Pin</span>
            <span>Port / Net Name</span>
            <span>Actions</span>
          </div>
          {Array.from({ length: outCount }, (_, idx) => {
            const key: PinKey = `y:${idx}`;
            const netVal = cleanNetLabel(component.outputLabels?.[idx]);
            const rawAlias = config.outputPins[idx]?.alias ?? '';
            const immVal = Boolean(config.outputPins[idx]?.immediate);
            return (
              <PinRow
                key={`out-${idx}`}
                side="y"
                index={idx}
                totalCount={outCount}
                netVal={netVal}
                rawAlias={rawAlias}
                resolvedName={outResolved[idx] ?? `out${idx}`}
                immVal={immVal}
                isHighlighted={activePin === key}
                isAliasExpanded={expandedAliases[key]}
                inputRef={(el) => {
                  inputRefs.current[key] = el;
                }}
                onActivate={() => setActivePin(key)}
                onDeactivate={() => setActivePin((cur) => (cur === key ? null : cur))}
                onFocusInput={() => focusPinInput(key)}
                onChangeNet={(nextNet) => onSetLabel?.(component.name, 'y', idx, nextNet)}
                onChangeAlias={(nextAlias) =>
                  onChangeConfig({
                    ...config,
                    outputPins: updatePinArray(config.outputPins, outCount, idx, { alias: nextAlias }),
                  })
                }
                onClearAlias={() => {
                  onChangeConfig({
                    ...config,
                    outputPins: updatePinArray(config.outputPins, outCount, idx, { alias: '' }),
                  });
                  setExpandedAliases((prev) => ({ ...prev, [key]: false }));
                }}
                onToggleAlias={(currentlyVisible) => toggleAliasRow(key, currentlyVisible)}
                onToggleImmediate={() =>
                  onChangeConfig({
                    ...config,
                    outputPins: updatePinArray(config.outputPins, outCount, idx, {
                      immediate: !immVal,
                    }),
                  })
                }
                onMove={onSetLabel ? (dir) => handleMovePin('y', idx, dir) : undefined}
                onInsertToken={
                  onInsertToken
                    ? () => onInsertToken(`out.${outResolved[idx] ?? `out${idx}`}`)
                    : undefined
                }
              />
            );
          })}
        </div>
      </div>
    </div>
  );
};
