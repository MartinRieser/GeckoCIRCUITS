// @vitest-environment jsdom
import { describe, expect, it, vi, afterEach } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { PropertiesPanel } from '../src/properties/PropertiesPanel';
import { LkComponentType } from '../src/model/constants';
import type { EditorComponent } from '../src/model/types';

afterEach(() => {
  cleanup();
  localStorage.clear();
});

const resistor: EditorComponent = {
  type: LkComponentType.RESISTOR,
  name: 'R.1',
  family: 'LK',
  position: [10, 10],
  orientation: 502,
  parameters: { param0: 200 },
  inputLabels: [],
  outputLabels: [],
};

const voltageSource: EditorComponent = {
  type: LkComponentType.VOLTAGE_SOURCE,
  name: 'V.1',
  family: 'LK',
  position: [5, 10],
  orientation: 500,
  parameters: { param0: 402, param1: 12, param2: 50, param3: 0, param4: 0 },
  inputLabels: [],
  outputLabels: [],
};

describe('PropertiesPanel Direct Manipulation Enhancements', () => {
  it('supports arrow-key nudging, wheel stepping when focused, reset to default, and live slider', () => {
    const onSetParameter = vi.fn();
    render(
      <PropertiesPanel
        component={resistor}
        onRename={vi.fn()}
        onSetParameter={onSetParameter}
        onSetLabel={vi.fn()}
      />,
    );

    const input = screen.getByDisplayValue('200') as HTMLInputElement;
    input.focus();
    fireEvent.keyDown(input, { key: 'ArrowUp' });
    expect(onSetParameter).toHaveBeenCalledWith('R.1', 'param0', 500);

    fireEvent.wheel(input, { deltaY: -100 });
    expect(onSetParameter).toHaveBeenCalledWith('R.1', 'param0', 500);

    // Reset button appears because param0=200 differs from default (1000)
    const resetBtn = screen.getByTestId('prop-reset-param0');
    fireEvent.click(resetBtn);
    expect(onSetParameter).toHaveBeenCalledWith('R.1', 'param0', 1000);

    // Slider toggle reveals range slider
    fireEvent.click(screen.getByTestId('prop-slider-toggle-param0'));
    expect(screen.getByTestId('prop-slider-param0')).toBeTruthy();
  });

  it('renders Simulation State bypass toggle and triggers onSetBypass', () => {
    const onSetBypass = vi.fn();
    render(
      <PropertiesPanel
        component={resistor}
        onRename={vi.fn()}
        onSetParameter={vi.fn()}
        onSetLabel={vi.fn()}
        bypassMode={null}
        onSetBypass={onSetBypass}
      />,
    );

    expect(screen.getByTestId('prop-bypass-bar')).toBeTruthy();
    fireEvent.click(screen.getByTestId('prop-bypass-open'));
    expect(onSetBypass).toHaveBeenCalledWith('R.1', 'open');

    fireEvent.click(screen.getByTestId('prop-bypass-short'));
    expect(onSetBypass).toHaveBeenCalledWith('R.1', 'short');
  });

  it('groups multi-parameter components into collapsible subgroups', () => {
    render(
      <PropertiesPanel
        component={voltageSource}
        onRename={vi.fn()}
        onSetParameter={vi.fn()}
        onSetLabel={vi.fn()}
      />,
    );

    expect(screen.getByTestId('prop-group-electrical')).toBeTruthy();
    expect(screen.getByTestId('prop-group-switching')).toBeTruthy();
  });
});
