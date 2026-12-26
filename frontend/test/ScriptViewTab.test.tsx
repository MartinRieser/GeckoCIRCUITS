// @vitest-environment jsdom
import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, cleanup } from '@testing-library/react';
import { ScriptViewTab } from '../src/properties/ScriptViewTab';
import type { EditorComponent } from '../src/model/types';
import { ControlComponentType } from '../src/model/constants';

describe('ScriptViewTab Component', () => {
  afterEach(() => {
    cleanup();
  });

  const dummyScriptComponent: EditorComponent = {
    type: ControlComponentType.SCRIPT,
    family: 'CONTROL',
    name: 'SCRIPT.1',
    position: [10, 10],
    orientation: 502,
    parameters: {
      sourceCode: 'yOUT[0] = xIN[0] * 3;',
      anzXIN: '1',
      anzYOUT: '1',
    },
    inputLabels: ['in_signal'],
    outputLabels: ['out_signal'],
  };

  it('renders empty state when component is null', () => {
    render(
      <ScriptViewTab
        component={null}
        onSetParameter={vi.fn()}
      />,
    );
    expect(screen.getByText('No Script Component Selected')).not.toBeNull();
  });

  it('renders script title, code textarea, and terminal pins', () => {
    const { container } = render(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={vi.fn()}
      />,
    );

    expect(screen.getByText('SCRIPT.1')).not.toBeNull();
    expect(screen.getByText('Function Block (Script)')).not.toBeNull();

    const textarea = container.querySelector('textarea');
    expect(textarea?.value).toBe('yOUT[0] = xIN[0] * 3;');

    expect(screen.getByLabelText(/Input Terminals/i)).not.toBeNull();
    expect(screen.getByLabelText(/Output Terminals/i)).not.toBeNull();
  });

  it('toggles syntax cheat sheet', () => {
    render(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={vi.fn()}
      />,
    );

    const cheatBtn = screen.getByRole('button', { name: /Cheat Sheet/i });
    fireEvent.click(cheatBtn);

    expect(screen.getByText(/Syntax Reference:/i)).not.toBeNull();
    expect(screen.getByRole('button', { name: /Hide Cheat Sheet/i })).not.toBeNull();
  });

  it('updates parameters and calls onSetParameter on Apply', () => {
    const onSetParameter = vi.fn();
    const { container } = render(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={onSetParameter}
      />,
    );

    const textarea = container.querySelector('textarea')!;
    fireEvent.change(textarea, { target: { value: 'yOUT[0] = xIN[0] + 10;' } });

    const applyBtn = screen.getByRole('button', { name: /Apply Script/i });
    fireEvent.click(applyBtn);

    expect(onSetParameter).toHaveBeenCalledWith('SCRIPT.1', 'sourceCode', 'yOUT[0] = xIN[0] + 10;');
    expect(onSetParameter).toHaveBeenCalledWith('SCRIPT.1', 'anzXIN', 1);
    expect(onSetParameter).toHaveBeenCalledWith('SCRIPT.1', 'anzYOUT', 1);
    expect(screen.getByText(/✓ Applied/i)).not.toBeNull();
  });

  it('changes input and output terminal counts', () => {
    const onSetParameter = vi.fn();
    render(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={onSetParameter}
      />,
    );

    const inInput = screen.getByLabelText(/Input Terminals/i);
    fireEvent.change(inInput, { target: { value: '3' } });
    expect(onSetParameter).toHaveBeenCalledWith('SCRIPT.1', 'anzXIN', 3);

    const outInput = screen.getByLabelText(/Output Terminals/i);
    fireEvent.change(outInput, { target: { value: '2' } });
    expect(onSetParameter).toHaveBeenCalledWith('SCRIPT.1', 'anzYOUT', 2);
  });

  it('renders live variable watch during simulation', () => {
    render(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={vi.fn()}
        scriptDebug={{
          status: 'RUNNING',
          breakpoints: { 'SCRIPT.1': [2] },
          debugPause: null,
          debugState: {
            simulationId: 'sim-1',
            paused: false,
            blocks: [
              {
                blockName: 'SCRIPT.1',
                line: 1,
                time: 0.005,
                dt: 1e-6,
                inputs: [2.5],
                outputs: [7.5],
                variables: { counter: 42 },
              },
            ],
          },
          onToggleBreakpoint: vi.fn(),
          onDebugResume: vi.fn(),
          onDebugStep: vi.fn(),
        }}
      />,
    );

    expect(screen.getByText('counter')).not.toBeNull();
    expect(screen.getByText('42')).not.toBeNull();
    expect(screen.getAllByText('in.in_signal').length).toBeGreaterThanOrEqual(2);
    expect(screen.getAllByText('out.out_signal').length).toBeGreaterThanOrEqual(2);
  });

  it('shows a single port/net input by default with opt-in alias row and live pinout preview', () => {
    const onSetParameter = vi.fn();
    render(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={onSetParameter}
        onSetLabel={vi.fn()}
      />,
    );

    // Live pinout preview SVG is rendered
    expect(screen.getByLabelText('Block pinout preview')).not.toBeNull();
    // Only one text input displays in_signal (no duplicate alias box by default)
    const netInputs = screen.getAllByDisplayValue('in_signal');
    expect(netInputs).toHaveLength(1);
    expect(screen.getAllByDisplayValue('out_signal')).toHaveLength(1);

    // Expanding the opt-in Alias row reveals the local alias input
    fireEvent.click(screen.getByRole('button', { name: 'Toggle local alias for x0' }));
    const aliasInput = screen.getByPlaceholderText('in_signal (same as net)') as HTMLInputElement;
    fireEvent.change(aliasInput, { target: { value: 'v_bus' } });
    expect(onSetParameter).toHaveBeenCalledWith(
      'SCRIPT.1',
      'blockConfig',
      expect.stringContaining('"alias":"v_bus"'),
    );

    // Typing an alias matching the net name must not blank the field
    fireEvent.change(aliasInput, { target: { value: 'in_signal' } });
    expect(aliasInput.value).toBe('in_signal');

    // Clicking a pin in the live pinout preview focuses its port/net input
    const previewPin = screen.getByRole('button', { name: /Edit input pin x0/i });
    fireEvent.click(previewPin);
    expect(document.activeElement).toBe(netInputs[0]);
  });

  it('supports +/- stepper buttons and transient empty count input without snapping mid-edit', () => {
    const onSetParameter = vi.fn();
    render(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={onSetParameter}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Add input pin' }));
    expect(onSetParameter).toHaveBeenCalledWith('SCRIPT.1', 'anzXIN', 2);

    fireEvent.click(screen.getByRole('button', { name: 'Remove input pin' }));
    expect(onSetParameter).toHaveBeenCalledWith('SCRIPT.1', 'anzXIN', 1);

    onSetParameter.mockClear();
    const inInput = screen.getByLabelText(/Input Terminals/i) as HTMLInputElement;
    fireEvent.change(inInput, { target: { value: '' } });
    expect(inInput.value).toBe('');
    expect(onSetParameter).not.toHaveBeenCalled();

    fireEvent.blur(inInput);
    expect(inInput.value).toBe('1');
  });

  it('reorders inputs and outputs (preserving raw labels, immediate flags, and PIN_EDGE triggers) and inserts tokens via row button, Shift+click, and Shift+Enter', () => {
    const onSetParameter = vi.fn();
    const onSetLabel = vi.fn();
    const multiPinScript: EditorComponent = {
      type: ControlComponentType.SCRIPT,
      family: 'CONTROL',
      name: 'SCRIPT.2',
      position: [10, 10],
      orientation: 502,
      parameters: {
        sourceCode: '// start',
        anzXIN: '2',
        anzYOUT: '2',
        blockConfig: JSON.stringify({
          inputPins: [
            { alias: 'v_bus', immediate: false },
            { alias: '', immediate: false },
          ],
          outputPins: [
            { alias: '', immediate: true },
            { alias: '', immediate: false },
          ],
          tasks: [
            {
              name: 'isr',
              triggerMode: 'PIN_EDGE',
              triggerPin: 0,
              edgeMode: 'RISING',
              threshold: 0.5,
              code: '// isr start',
            },
          ],
          boxHalfWidth: 3,
          headerPath: '',
          headerAutoSync: false,
        }),
      },
      inputLabels: ['/v_dc', 'i_u'],
      outputLabels: ['d_u', 'd_v'],
    };

    const { container, rerender } = render(
      <ScriptViewTab
        component={multiPinScript}
        onSetParameter={onSetParameter}
        onSetLabel={onSetLabel}
      />,
    );

    // 1. Move input pin x0 down -> swaps raw net labels (preserving leading '/'), swaps alias, and remaps PIN_EDGE triggerPin 0 -> 1
    fireEvent.click(screen.getByRole('button', { name: 'Move x0 down' }));
    expect(onSetLabel).toHaveBeenCalledWith('SCRIPT.2', 'x', 0, 'i_u');
    expect(onSetLabel).toHaveBeenCalledWith('SCRIPT.2', 'x', 1, '/v_dc');
    const inCfgCall = onSetParameter.mock.calls.find((c) => c[1] === 'blockConfig');
    expect(inCfgCall).toBeDefined();
    const afterInMove = JSON.parse(String(inCfgCall![2]));
    expect(afterInMove.inputPins[0].alias).toBe('');
    expect(afterInMove.inputPins[1].alias).toBe('v_bus');
    expect(afterInMove.tasks[0].triggerPin).toBe(1);

    // 2. Move output pin y0 down -> swaps net labels and swaps immediate flag y0 -> y1
    onSetParameter.mockClear();
    fireEvent.click(screen.getByRole('button', { name: 'Move y0 down' }));
    expect(onSetLabel).toHaveBeenCalledWith('SCRIPT.2', 'y', 0, 'd_v');
    expect(onSetLabel).toHaveBeenCalledWith('SCRIPT.2', 'y', 1, 'd_u');
    const outCfgCall = onSetParameter.mock.calls.find((c) => c[1] === 'blockConfig');
    expect(outCfgCall).toBeDefined();
    const afterOutMove = JSON.parse(String(outCfgCall![2]));
    expect(afterOutMove.outputPins[0].immediate).toBe(false);
    expect(afterOutMove.outputPins[1].immediate).toBe(true);

    // 3. Non-vacuous token insertion assertions on the active task code textarea
    const textarea = container.querySelector('textarea')!;
    const initialLines = textarea.value.split('\n');
    expect(initialLines).toEqual(['// isr start']);

    // Row insert button (↵) appends out.d_u on a new line
    fireEvent.click(screen.getByRole('button', { name: 'Insert out.d_u' }));
    expect(textarea.value.split('\n')).toEqual(['// isr start', 'out.d_u']);

    // Shift+click on preview pin x0 appends in.v_dc (after swap, x0 has empty alias and label '/v_dc')
    const previewIn0 = screen.getByRole('button', { name: /Edit input pin x0/i });
    fireEvent.click(previewIn0, { shiftKey: true });
    expect(textarea.value.split('\n')).toEqual(['// isr start', 'out.d_u', 'in.v_dc']);

    // Keyboard Shift+Enter on preview pin y1 appends out.d_v on a new line
    const previewOut1 = screen.getByRole('button', { name: /Edit output pin y1/i });
    fireEvent.keyDown(previewOut1, { key: 'Enter', shiftKey: true });
    expect(textarea.value.split('\n')).toEqual(['// isr start', 'out.d_u', 'in.v_dc', 'out.d_v']);

    // 4. Reorder buttons are hidden when onSetLabel is omitted
    rerender(
      <ScriptViewTab
        component={multiPinScript}
        onSetParameter={onSetParameter}
      />,
    );
    expect(screen.queryByRole('button', { name: 'Move x0 down' })).toBeNull();
  });

  it('edits staticCode in Helpers tab and applies atomically via onPatchParameters', () => {
    const onSetParameter = vi.fn();
    const onPatchParameters = vi.fn();
    const compWithHelpers: EditorComponent = {
      ...dummyScriptComponent,
      parameters: {
        ...dummyScriptComponent.parameters,
        staticCode: 'double gain(double x) { return x * 2.0; }',
      },
    };
    const { container } = render(
      <ScriptViewTab
        component={compWithHelpers}
        onSetParameter={onSetParameter}
        onPatchParameters={onPatchParameters}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Helpers' }));
    const textarea = container.querySelector('textarea')!;
    expect(textarea.value).toContain('gain');

    fireEvent.change(textarea, {
      target: { value: 'double gain(double x) { return x * 3.0; }' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Apply Script/i }));

    expect(onPatchParameters).toHaveBeenCalledTimes(1);
    expect(onPatchParameters).toHaveBeenCalledWith(
      'SCRIPT.1',
      expect.objectContaining({
        staticCode: 'double gain(double x) { return x * 3.0; }',
      }),
    );
    expect(onSetParameter).not.toHaveBeenCalled();
  });

  it('renders inline compileError banner and hides it when null', () => {
    const { rerender } = render(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={vi.fn()}
        compileError="Unknown function 'typo' at line 2"
      />,
    );
    const alert = screen.getByRole('alert');
    expect(alert.textContent).toContain("Unknown function 'typo' at line 2");

    rerender(
      <ScriptViewTab
        component={dummyScriptComponent}
        onSetParameter={vi.fn()}
        compileError={null}
      />,
    );
    expect(screen.queryByRole('alert')).toBeNull();
  });
});
