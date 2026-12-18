// @vitest-environment jsdom
import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, cleanup } from '@testing-library/react';
import { CalculatorsModal } from '../src/modals/CalculatorsModal';
import { ReportModal } from '../src/modals/ReportModal';
import { captureSchematicSvgSnapshot } from '../src/tools/htmlReport';
import { LkComponentType } from '../src/model/constants';
import type { EditorComponent } from '../src/model/types';

afterEach(cleanup);

function makeComponent(
  name: string,
  type: number,
  family: 'LK' | 'CONTROL' | 'THERM' = 'LK',
): EditorComponent {
  return {
    type,
    name,
    family,
    position: [10, 10],
    orientation: 0,
    parameters: { param0: 1 },
    inputLabels: [],
    outputLabels: [],
  };
}

describe('CalculatorsModal', () => {
  it('closes on window Escape key without needing container focus', () => {
    const onClose = vi.fn();
    render(<CalculatorsModal isOpen={true} onClose={onClose} />);
    expect(screen.getByTestId('calculators-modal')).toBeTruthy();

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('supports clearing numeric inputs and entering negative ambient temperature', () => {
    render(<CalculatorsModal isOpen={true} onClose={() => {}} />);
    fireEvent.click(screen.getByTestId('calc-tab-heatsink'));

    const taInput = screen.getByLabelText('Ambient Ta (°C)') as HTMLInputElement;
    fireEvent.change(taInput, { target: { value: '' } });
    expect(taInput.value).toBe('');

    fireEvent.change(taInput, { target: { value: '-10' } });
    expect(taInput.value).toBe('-10');
    // At Ta = -10, default TjMax = 125, P = 15, Rjc = 0.8, Rcs = 0.4 -> Rsa,max = (135/15) - 1.2 = 7.80 K/W
    expect(screen.getByTestId('calc-results').textContent).toContain('7.80 K/W');
  });

  it('offers distinct Lr/Lm Apply buttons for inductors on LLC tab and Rtop/Rbot for resistors on Divider tab', () => {
    const onApplyValue = vi.fn();
    const { rerender } = render(
      <CalculatorsModal
        isOpen={true}
        onClose={() => {}}
        selectedComponent={makeComponent('L.1', LkComponentType.INDUCTOR)}
        onApplyValue={onApplyValue}
      />,
    );

    fireEvent.click(screen.getByTestId('calc-tab-llc'));
    const applyLr = screen.getByTestId('calc-apply-llc-lr');
    const applyLm = screen.getByTestId('calc-apply-llc-lm');
    expect(applyLr).toBeTruthy();
    expect(applyLm).toBeTruthy();

    fireEvent.click(applyLm);
    expect(onApplyValue).toHaveBeenCalledWith('L.1', 'param0', expect.any(Number));

    rerender(
      <CalculatorsModal
        isOpen={true}
        onClose={() => {}}
        selectedComponent={makeComponent('R.1', LkComponentType.RESISTOR)}
        onApplyValue={onApplyValue}
      />,
    );
    fireEvent.click(screen.getByTestId('calc-tab-divider'));
    expect(screen.getByTestId('calc-apply-div-rtop')).toBeTruthy();
    expect(screen.getByTestId('calc-apply-div-rbot')).toBeTruthy();
  });

  it('copies active tab summary via Copy Summary button', () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    });

    render(<CalculatorsModal isOpen={true} onClose={() => {}} />);
    fireEvent.click(screen.getByTestId('calc-copy-btn'));
    expect(writeText).toHaveBeenCalledTimes(1);
    expect(writeText.mock.calls[0][0]).toContain('Buck:');
  });
});

describe('ReportModal & captureSchematicSvgSnapshot', () => {
  it('closes on Escape, counts only non-time waveform signals, and sanitizes downloaded filename', () => {
    const onClose = vi.fn();
    const createObjectURL = vi.fn(() => 'blob:mock-report');
    const revokeObjectURL = vi.fn();
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true });
    Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true });

    const origCreateElement = document.createElement.bind(document);
    let capturedAnchor: HTMLAnchorElement | null = null;
    const createSpy = vi.spyOn(document, 'createElement').mockImplementation(((tagName: string) => {
      const el = origCreateElement(tagName);
      if (tagName.toLowerCase() === 'a') {
        capturedAnchor = el as HTMLAnchorElement;
        vi.spyOn(capturedAnchor, 'click').mockImplementation(() => {});
      }
      return el;
    }) as typeof document.createElement);

    try {
      render(
        <ReportModal
          isOpen={true}
          onClose={onClose}
          circuitName={'bad:name/buck*conv?.ipes'}
          tEndStr="20ms"
          dtStr="1us"
          solver="trapezoidal"
          components={[makeComponent('R.1', LkComponentType.RESISTOR)]}
          wires={[]}
          results={{
            time: [0, 1e-3],
            '0': [0, 0],
            'V(out)': [0, 12],
            'I(L.1)': [0, 2],
          }}
          diagnostics={[]}
        />,
      );

      expect(screen.getByTestId('report-modal').textContent).toContain('2 waveform signals');

      fireEvent.click(screen.getByTestId('report-export-btn'));
      expect(createObjectURL).toHaveBeenCalledTimes(1);
      expect(capturedAnchor).not.toBeNull();
      expect(capturedAnchor!.download).toBe('bad_name_buck_conv_-report.html');
      expect(onClose).toHaveBeenCalledTimes(1);

      // Escape also closes cleanly when open
      onClose.mockClear();
      fireEvent.keyDown(window, { key: 'Escape' });
      expect(onClose).toHaveBeenCalledTimes(1);
    } finally {
      createSpy.mockRestore();
    }
  });

  it('captures clean schematic SVG snapshot with viewBox and stripped editor hit-targets', () => {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('width', '640');
    svg.setAttribute('height', '480');

    const bgRect = document.createElementNS('http://www.w3.org/2000/svg', 'rect');
    bgRect.setAttribute('width', '640');
    bgRect.setAttribute('height', '480');
    svg.appendChild(bgRect);

    const hitArea = document.createElementNS('http://www.w3.org/2000/svg', 'rect');
    hitArea.setAttribute('class', 'component-hit-area');
    svg.appendChild(hitArea);

    const termHit = document.createElementNS('http://www.w3.org/2000/svg', 'circle');
    termHit.setAttribute('class', 'terminal-hit');
    svg.appendChild(termHit);

    const part = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    part.setAttribute('d', 'M 10 10 L 50 10');
    svg.appendChild(part);

    const snapshot = captureSchematicSvgSnapshot(svg);
    expect(snapshot).not.toBeNull();
    expect(snapshot).toContain('viewBox="0 0 640 480"');
    expect(snapshot).toContain('<style>');
    expect(snapshot).toContain('M 10 10 L 50 10');
    expect(snapshot).not.toContain('component-hit-area');
    expect(snapshot).not.toContain('terminal-hit');
  });
});
