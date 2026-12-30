import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { PropertiesPanel } from '../src/properties/PropertiesPanel';
import { SimConfigModal } from '../src/simulation/SimConfigModal';
import { SimulationPropertiesPanel } from '../src/properties/SimulationPropertiesPanel';
import { ContextMenu } from '../src/canvas/ContextMenu';
import { ComponentSymbol } from '../src/canvas/symbols';
import { ENUM_OPTIONS_PARAM_KEY } from '../src/model/constantEnum';
import { ControlComponentType, Orientation } from '../src/model/constants';
import type { EditorComponent } from '../src/model/types';

const START_MODE_OPTIONS = [
  { value: 0, label: 'Align + I-f + ASC', hint: 'Aligned I-f start with ASC braking on reversal' },
  { value: 1, label: 'Damped I-f + Angle Hold', hint: 'Damped I-f start with angle-seeded active reversal' },
  { value: 2, label: 'HFI + Ortega Hybrid FOC', hint: 'Pulsating HFI + Ortega hybrid sensorless FOC' },
];

function makeConst(overrides: Partial<EditorComponent> = {}): EditorComponent {
  return {
    type: ControlComponentType.CONSTANT,
    name: 'K1',
    family: 'CONTROL',
    position: [10, 10],
    orientation: Orientation.NORTH_SOUTH,
    parameters: { param0: 0 },
    inputLabels: [],
    outputLabels: ['out'],
    ...overrides,
  };
}

function makeStartModeConst(value = 0): EditorComponent {
  return makeConst({
    name: 'START_MODE',
    type: 3, // legacy CONTROL constant
    parameters: {
      param0: value,
      [ENUM_OPTIONS_PARAM_KEY]: JSON.stringify(START_MODE_OPTIONS),
    },
    outputLabels: ['start_mode'],
  });
}

describe('Constant block enum UI', () => {
  it('renders plain numeric field and Configure Enum Values button when unconfigured', () => {
    const onSetParameter = vi.fn();
    render(
      <PropertiesPanel
        component={makeConst({ parameters: { param0: 5 } })}
        onRename={vi.fn()}
        onSetParameter={onSetParameter}
        onSetLabel={vi.fn()}
      />,
    );

    expect(screen.queryByTestId('constant-enum-select')).toBeNull();
    expect(screen.getByTestId('constant-enum-config-toggle').textContent).toContain('Configure Enum Values');
    expect(screen.getByDisplayValue('5')).toBeTruthy();
  });

  it('renders enum dropdown with active hint for legacy CONTROL type 3 and updates param0', () => {
    const onSetParameter = vi.fn();
    render(
      <PropertiesPanel
        component={makeStartModeConst(0)}
        onRename={vi.fn()}
        onSetParameter={onSetParameter}
        onSetLabel={vi.fn()}
      />,
    );

    const select = screen.getByTestId('constant-enum-select') as HTMLSelectElement;
    expect(select.value).toBe('0');
    expect(screen.getByText('Aligned I-f start with ASC braking on reversal')).toBeTruthy();

    fireEvent.change(select, { target: { value: '2' } });
    expect(onSetParameter).toHaveBeenCalledWith('START_MODE', 'param0', 2);
  });

  it('configures enum options and clears back to numeric mode', () => {
    const onSetParameter = vi.fn();
    const { rerender } = render(
      <PropertiesPanel
        component={makeConst({ parameters: { param0: 0 } })}
        onRename={vi.fn()}
        onSetParameter={onSetParameter}
        onSetLabel={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByTestId('constant-enum-config-toggle'));
    fireEvent.click(screen.getByRole('button', { name: '+ Add Option' }));
    fireEvent.change(screen.getByLabelText('Enum option 1 label'), { target: { value: 'Fast' } });
    fireEvent.click(screen.getByRole('button', { name: 'Apply Enum Options' }));

    expect(onSetParameter).toHaveBeenCalledWith(
      'K1',
      ENUM_OPTIONS_PARAM_KEY,
      JSON.stringify([{ value: 0, label: 'Fast' }]),
    );

    rerender(
      <PropertiesPanel
        component={makeStartModeConst(0)}
        onRename={vi.fn()}
        onSetParameter={onSetParameter}
        onSetLabel={vi.fn()}
      />,
    );
    fireEvent.click(screen.getByTestId('constant-enum-config-toggle'));
    fireEvent.click(screen.getByRole('button', { name: 'Use Numeric Mode' }));
    expect(onSetParameter).toHaveBeenCalledWith('START_MODE', ENUM_OPTIONS_PARAM_KEY, '');
  });

  it('surfaces enum mode selectors in SimConfigModal only when present', () => {
    const onSetParameter = vi.fn();
    const startMode = makeStartModeConst(1);

    const { rerender } = render(
      <SimConfigModal
        isOpen
        onClose={vi.fn()}
        circuitId="c1"
        onRunSimulation={vi.fn()}
        onSetParameter={onSetParameter}
        components={[makeConst()]}
      />,
    );
    expect(screen.queryByTestId('sim-config-enum-inputs')).toBeNull();

    rerender(
      <SimConfigModal
        isOpen
        onClose={vi.fn()}
        circuitId="c1"
        onRunSimulation={vi.fn()}
        onSetParameter={onSetParameter}
        components={[startMode]}
      />,
    );
    expect(screen.getByTestId('sim-config-enum-inputs')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('START_MODE'), { target: { value: '2' } });
    expect(onSetParameter).toHaveBeenCalledWith('START_MODE', 'param0', 2);
  });

  it('surfaces enum mode selectors in SimulationPropertiesPanel only when present', () => {
    const onSetParameter = vi.fn();
    const startMode = makeStartModeConst(1);

    const { rerender } = render(
      <SimulationPropertiesPanel
        circuitId="c1"
        status={null}
        progress={0}
        components={[makeConst()]}
        results={null}
        selectedScope="SCOPE"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onSetParameter={onSetParameter}
      />,
    );
    expect(screen.queryByTestId('sim-panel-enum-inputs')).toBeNull();

    rerender(
      <SimulationPropertiesPanel
        circuitId="c1"
        status={null}
        progress={0}
        components={[startMode]}
        results={null}
        selectedScope="SCOPE"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onSetParameter={onSetParameter}
      />,
    );
    expect(screen.getByTestId('sim-panel-enum-inputs')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('START_MODE'), { target: { value: '0' } });
    expect(onSetParameter).toHaveBeenCalledWith('START_MODE', 'param0', 0);
  });

  it('shows Mode submenu in ContextMenu for enum Constant and updates param0', () => {
    const onSetParameter = vi.fn();
    const startMode = makeStartModeConst(0);

    render(
      <ContextMenu
        x={100}
        y={100}
        target={{ type: 'component', name: 'START_MODE', gridX: 6, gridY: 42 }}
        component={startMode}
        components={[startMode]}
        onClose={vi.fn()}
        onSetParameter={onSetParameter}
      />,
    );

    const modeBtn = screen.getByRole('button', { name: /Mode: Align \+ I-f \+ ASC/i });
    fireEvent.click(modeBtn);
    fireEvent.click(screen.getByRole('button', { name: /HFI \+ Ortega Hybrid FOC \(2\)/i }));
    expect(onSetParameter).toHaveBeenCalledWith('START_MODE', 'param0', 2);
  });

  it('renders numeric value inside Constant symbol when enum-configured and k when plain', () => {
    const { container: plain } = render(
      <svg>
        <ComponentSymbol component={makeConst({ parameters: { param0: 5 } })} dpix={16} />
      </svg>,
    );
    expect(plain.textContent).toBe('k');

    const { container: withEnum } = render(
      <svg>
        <ComponentSymbol component={makeStartModeConst(2)} dpix={16} />
      </svg>,
    );
    expect(withEnum.textContent).toBe('2');

    // Missing param0 falls back consistently to DEFAULT_CONSTANT_VALUE (1)
    const missingParam = makeStartModeConst(0);
    delete missingParam.parameters.param0;
    const { container: withDefault } = render(
      <svg>
        <ComponentSymbol component={missingParam} dpix={16} />
      </svg>,
    );
    expect(withDefault.textContent).toBe('1');
  });
});
