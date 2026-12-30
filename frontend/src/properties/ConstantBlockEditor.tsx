/**
 * Inspector editor for Constant control blocks (`CTRL_CONSTANT` / 1005 and
 * legacy `CONTROL` / type 3) with optional enum value definitions.
 *
 * When enum options are configured (`enumOptions` parameter), displays a
 * dropdown selector for `param0` with active option hint. When none are
 * configured, delegates to the standard numeric `SemanticParameterField`.
 */
import React, { useEffect, useMemo, useRef, useState } from 'react';
import type { EditorComponent } from '../model/types';
import type { ParameterDef } from '../model/componentSchema';
import {
  DEFAULT_CONSTANT_VALUE,
  ENUM_OPTIONS_PARAM_KEY,
  nextAvailableEnumValue,
  parseConstantEnumOptions,
  resolveActiveConstantEnumOption,
  serializeConstantEnumOptions,
  type ConstantEnumOption,
} from '../model/constantEnum';

export interface ConstantBlockEditorProps {
  component: EditorComponent;
  valueDef: ParameterDef;
  onSetParameter: (name: string, key: string, value: number | string) => void;
  renderNumericField: () => React.ReactNode;
}

interface DraftRow {
  id: number;
  valueStr: string;
  label: string;
  hint: string;
}

function toDraftRows(options: ConstantEnumOption[], nextId: () => number): DraftRow[] {
  return options.map((opt) => ({
    id: nextId(),
    valueStr: String(opt.value),
    label: opt.label,
    hint: opt.hint ?? '',
  }));
}

export function ConstantBlockEditor({
  component,
  valueDef,
  onSetParameter,
  renderNumericField,
}: ConstantBlockEditorProps) {
  const idCounterRef = useRef(1);
  const allocId = () => idCounterRef.current++;

  const enumOptions = useMemo(
    () => parseConstantEnumOptions(component),
    [component.parameters?.[ENUM_OPTIONS_PARAM_KEY]],
  );
  const serializedOptions = useMemo(
    () => serializeConstantEnumOptions(enumOptions),
    [enumOptions],
  );
  const activeOption = useMemo(
    () => resolveActiveConstantEnumOption(component, enumOptions),
    [component.parameters?.param0, enumOptions],
  );

  const currentValue = Number(
    component.parameters?.param0 ?? valueDef.defaultValue ?? DEFAULT_CONSTANT_VALUE,
  );
  const hasEnum = enumOptions.length > 0;

  const [configOpen, setConfigOpen] = useState(false);
  const [draftRows, setDraftRows] = useState<DraftRow[]>(() =>
    toDraftRows(enumOptions, allocId),
  );
  const [error, setError] = useState<string | null>(null);
  const [savedFeedback, setSavedFeedback] = useState(false);
  const feedbackTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    return () => {
      if (feedbackTimerRef.current !== null) {
        clearTimeout(feedbackTimerRef.current);
      }
    };
  }, []);

  const syncKey = `${component.name}|${serializedOptions}`;
  useEffect(() => {
    setDraftRows(toDraftRows(enumOptions, allocId));
    setError(null);
    setConfigOpen(false);
  }, [syncKey]);

  const handleMoveRow = (idx: number, delta: -1 | 1) => {
    const target = idx + delta;
    if (target < 0 || target >= draftRows.length) return;
    const next = [...draftRows];
    const tmp = next[idx];
    next[idx] = next[target];
    next[target] = tmp;
    setDraftRows(next);
  };

  const handleAddRow = () => {
    const usedOptions: ConstantEnumOption[] = [];
    for (const r of draftRows) {
      const v = Number(r.valueStr);
      if (Number.isFinite(v)) {
        usedOptions.push({ value: v, label: r.label || 'tmp' });
      }
    }
    const nextVal = nextAvailableEnumValue(usedOptions);
    setDraftRows((prev) => [
      ...prev,
      { id: allocId(), valueStr: String(nextVal), label: `Mode ${nextVal}`, hint: '' },
    ]);
    setError(null);
  };

  const handleApplyOptions = () => {
    if (draftRows.length === 0) {
      setError(null);
      onSetParameter(component.name, ENUM_OPTIONS_PARAM_KEY, '');
      setConfigOpen(false);
      return;
    }

    const parsed: ConstantEnumOption[] = [];
    for (let i = 0; i < draftRows.length; i++) {
      const row = draftRows[i];
      const rawVal = row.valueStr.trim();
      const numVal = Number(rawVal);
      if (!rawVal || !Number.isFinite(numVal)) {
        setError(`Row ${i + 1}: value must be a valid finite number.`);
        return;
      }
      const label = row.label.trim();
      if (!label) {
        setError(`Row ${i + 1}: label cannot be empty.`);
        return;
      }
      if (parsed.some((p) => Math.abs(p.value - numVal) < 1e-9)) {
        setError(`Duplicate value ${numVal} in row ${i + 1}. Values must be unique.`);
        return;
      }
      const hint = row.hint.trim();
      parsed.push(hint ? { value: numVal, label, hint } : { value: numVal, label });
    }

    setError(null);
    onSetParameter(component.name, ENUM_OPTIONS_PARAM_KEY, serializeConstantEnumOptions(parsed));
    setSavedFeedback(true);
    if (feedbackTimerRef.current !== null) {
      clearTimeout(feedbackTimerRef.current);
    }
    feedbackTimerRef.current = setTimeout(() => {
      feedbackTimerRef.current = null;
      setSavedFeedback(false);
    }, 1500);
  };

  return (
    <div className="prop-section">
      <div className="prop-section-title">
        <span>Control Parameters</span>
      </div>

      <div className="prop-fields-list">
        {hasEnum ? (
          <div className="prop-field">
            <div className="prop-field-header">
              <label className="prop-label" htmlFor="constant-enum-select" title={valueDef.description}>
                {valueDef.label}
              </label>
            </div>
            <select
              id="constant-enum-select"
              data-testid="constant-enum-select"
              aria-label="Constant enum value"
              className="prop-select"
              value={activeOption ? String(activeOption.value) : '__custom__'}
              onChange={(e) => {
                if (e.target.value === '__custom__') return;
                onSetParameter(component.name, 'param0', Number(e.target.value));
              }}
            >
              {!activeOption && (
                <option value="__custom__">Custom ({currentValue})</option>
              )}
              {enumOptions.map((opt) => (
                <option key={opt.value} value={String(opt.value)} title={opt.hint}>
                  {opt.label} ({opt.value})
                </option>
              ))}
            </select>
            {activeOption?.hint && (
              <div className="prop-desc-hint" style={{ margin: '2px 0 0 0' }}>
                {activeOption.hint}
              </div>
            )}
          </div>
        ) : (
          renderNumericField()
        )}
      </div>

      <div style={{ marginTop: 10, borderTop: '1px solid rgba(148,163,184,0.2)', paddingTop: 8 }}>
        <button
          type="button"
          className="btn-secondary"
          data-testid="constant-enum-config-toggle"
          style={{ width: '100%', fontSize: 11, padding: '4px 8px', textAlign: 'left' }}
          onClick={() => setConfigOpen((prev) => !prev)}
        >
          {hasEnum
            ? `${configOpen ? '▾' : '▸'} Enum Configuration (${enumOptions.length})`
            : `${configOpen ? '▾' : '+'} Configure Enum Values`}
        </button>

        {configOpen && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 6, marginTop: 8 }}>
            {draftRows.length === 0 && (
              <div className="prop-desc-hint" style={{ margin: 0 }}>
                Define named options mapping readable labels to numeric values.
              </div>
            )}
            {draftRows.map((row, idx) => (
              <div
                key={row.id}
                style={{
                  display: 'flex',
                  flexDirection: 'column',
                  gap: 4,
                  padding: '6px',
                  borderRadius: 4,
                  border: '1px solid rgba(148,163,184,0.2)',
                  background: 'rgba(15,23,42,0.25)',
                }}
              >
                <div style={{ display: 'flex', gap: 4, alignItems: 'center' }}>
                  <input
                    type="text"
                    className="prop-input"
                    aria-label={`Enum option ${idx + 1} value`}
                    placeholder="Value"
                    style={{ width: 54, flex: 'none', fontSize: 11, padding: '2px 5px' }}
                    value={row.valueStr}
                    onChange={(e) => {
                      const val = e.target.value;
                      setDraftRows((prev) =>
                        prev.map((r) => (r.id === row.id ? { ...r, valueStr: val } : r)),
                      );
                    }}
                  />
                  <input
                    type="text"
                    className="prop-input"
                    aria-label={`Enum option ${idx + 1} label`}
                    placeholder="Label (e.g. Align + I-f)"
                    style={{ flex: 1, minWidth: 0, fontSize: 11, padding: '2px 5px' }}
                    value={row.label}
                    onChange={(e) => {
                      const val = e.target.value;
                      setDraftRows((prev) =>
                        prev.map((r) => (r.id === row.id ? { ...r, label: val } : r)),
                      );
                    }}
                  />
                  {draftRows.length > 1 && (
                    <>
                      <button
                        type="button"
                        className="action-icon-btn"
                        disabled={idx === 0}
                        aria-label={`Move enum option ${idx + 1} up`}
                        style={{ fontSize: 10, padding: '1px 4px' }}
                        onClick={() => handleMoveRow(idx, -1)}
                      >
                        ↑
                      </button>
                      <button
                        type="button"
                        className="action-icon-btn"
                        disabled={idx === draftRows.length - 1}
                        aria-label={`Move enum option ${idx + 1} down`}
                        style={{ fontSize: 10, padding: '1px 4px' }}
                        onClick={() => handleMoveRow(idx, 1)}
                      >
                        ↓
                      </button>
                    </>
                  )}
                  <button
                    type="button"
                    className="action-icon-btn"
                    aria-label={`Remove enum option ${idx + 1}`}
                    style={{ fontSize: 10, padding: '1px 4px' }}
                    onClick={() => {
                      setDraftRows((prev) => prev.filter((r) => r.id !== row.id));
                      setError(null);
                    }}
                  >
                    ✕
                  </button>
                </div>
                <input
                  type="text"
                  className="prop-input"
                  aria-label={`Enum option ${idx + 1} hint`}
                  placeholder="Optional hint / description"
                  style={{ fontSize: 11, padding: '2px 5px' }}
                  value={row.hint}
                  onChange={(e) => {
                    const val = e.target.value;
                    setDraftRows((prev) =>
                      prev.map((r) => (r.id === row.id ? { ...r, hint: val } : r)),
                    );
                  }}
                />
              </div>
            ))}

            {error && (
              <div className="prop-field-error" role="alert">
                {error}
              </div>
            )}

            <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
              <button
                type="button"
                className="btn-secondary"
                style={{ fontSize: 11, padding: '3px 8px' }}
                onClick={handleAddRow}
              >
                + Add Option
              </button>
              <button
                type="button"
                className="action-btn"
                style={{ fontSize: 11, padding: '3px 10px' }}
                onClick={handleApplyOptions}
              >
                {savedFeedback ? '✓ Applied' : 'Apply Enum Options'}
              </button>
              {hasEnum && (
                <button
                  type="button"
                  className="btn-secondary"
                  style={{ fontSize: 11, padding: '3px 8px' }}
                  onClick={() => {
                    setError(null);
                    onSetParameter(component.name, ENUM_OPTIONS_PARAM_KEY, '');
                    setConfigOpen(false);
                  }}
                >
                  Use Numeric Mode
                </button>
              )}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
