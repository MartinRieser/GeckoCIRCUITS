/**
 * Shared dropdown selector list for enum-configured Constant control blocks.
 * Reused in both SimConfigModal and SimulationPropertiesPanel.
 */
import { useMemo } from 'react';
import type { EditorComponent } from '../model/types';
import {
  DEFAULT_CONSTANT_VALUE,
  findEnumConstantBlocks,
  parseConstantEnumOptions,
  resolveActiveConstantEnumOption,
} from '../model/constantEnum';

export interface CircuitEnumInputsSectionProps {
  components: EditorComponent[];
  onSetParameter?: (name: string, key: string, value: number | string) => void;
  idPrefix: string;
  testId: string;
  title: string;
  sectionClassName: string;
  titleClassName: string;
  disabled?: boolean;
}

export function CircuitEnumInputsSection({
  components,
  onSetParameter,
  idPrefix,
  testId,
  title,
  sectionClassName,
  titleClassName,
  disabled = false,
}: CircuitEnumInputsSectionProps) {
  const enumConstants = useMemo(() => findEnumConstantBlocks(components), [components]);

  if (enumConstants.length === 0 || !onSetParameter) {
    return null;
  }

  return (
    <div className={sectionClassName} data-testid={testId}>
      <div className={titleClassName}>{title}</div>
      <div className="prop-fields-list">
        {enumConstants.map((comp) => {
          const opts = parseConstantEnumOptions(comp);
          const active = resolveActiveConstantEnumOption(comp, opts);
          const currentVal = Number(comp.parameters?.param0 ?? DEFAULT_CONSTANT_VALUE);
          const selectId = `${idPrefix}-${comp.name}`;
          return (
            <div key={comp.name} className="prop-field">
              <label className="prop-label" htmlFor={selectId}>
                {comp.name}
              </label>
              <select
                id={selectId}
                className="prop-select"
                value={active ? String(active.value) : '__custom__'}
                disabled={disabled}
                onChange={(e) => {
                  if (e.target.value === '__custom__') return;
                  onSetParameter(comp.name, 'param0', Number(e.target.value));
                }}
              >
                {!active && (
                  <option value="__custom__">Custom ({currentVal})</option>
                )}
                {opts.map((opt) => (
                  <option key={opt.value} value={String(opt.value)} title={opt.hint}>
                    {opt.label} ({opt.value})
                  </option>
                ))}
              </select>
              {active?.hint && (
                <div className="prop-desc-hint" style={{ margin: '2px 0 0 0' }}>
                  {active.hint}
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}
