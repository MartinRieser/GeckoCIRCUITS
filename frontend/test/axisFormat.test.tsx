// @vitest-environment jsdom
import { describe, expect, it, afterEach } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { computeAxisTicks, formatSignificant, parseReadoutDigits } from '../src/simulation/axisFormat';
import { ScopeViewTab } from '../src/simulation/ScopeViewTab';
import type { EditorComponent } from '../src/model/types';

afterEach(() => {
  cleanup();
  localStorage.clear();
});

describe('axisFormat & significant digits', () => {
  it('parses readout digits safely', () => {
    expect(parseReadoutDigits(null)).toBe('auto');
    expect(parseReadoutDigits('auto')).toBe('auto');
    expect(parseReadoutDigits('6')).toBe(6);
    expect(parseReadoutDigits('2')).toBe('auto');
    expect(parseReadoutDigits('10')).toBe('auto');
  });

  it('formats significant digits with SI prefixes', () => {
    expect(formatSignificant(400.123456, 'V', 6)).toBe('400.123 V');
    expect(formatSignificant(0.051234, 'V', 4)).toBe('51.23 mV');
    expect(formatSignificant(0, 'A', 5)).toBe('0 A');
  });

  it('switches to base + offset ticks when ripple is tiny compared to DC offset', () => {
    const res = computeAxisTicks(399.95, 400.05, 4, 'V', 6);
    expect(res.baseLabel).toBe('400 V');
    expect(res.ticks).toHaveLength(5);
    expect(res.ticks[0].label).toBe('-50 mV');
    expect(res.ticks[2].label).toBe('0');
    expect(res.ticks[4].label).toBe('+50 mV');
  });

  it('keeps standard ticks when span is large relative to magnitude', () => {
    const res = computeAxisTicks(-10, 10, 4, 'V', 3);
    expect(res.baseLabel).toBeNull();
    expect(res.ticks[0].label).toBe('-10 V');
    expect(res.ticks[2].label).toBe('0 V');
    expect(res.ticks[4].label).toBe('10 V');
  });

  it('renders base+offset label and Digits selector in ScopeViewTab', () => {
    const comps: EditorComponent[] = [
      {
        type: 1003,
        name: 'SCOPE.1',
        family: 'SCOPE',
        position: [10, 10],
        orientation: 0,
        parameters: {},
        inputLabels: ['V_bus'],
        outputLabels: [],
      },
    ];
    const results = {
      time: [0, 1e-4, 2e-4, 3e-4],
      V_bus: [399.98, 400.02, 399.99, 400.01],
    };

    const { container } = render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={comps}
        results={results}
        displayLayout="overlay"
      />,
    );

    expect(screen.getByTestId('axis-base-label').textContent).toContain('400');

    const sel = screen.getByTestId('scope-digits-select') as HTMLSelectElement;
    fireEvent.change(sel, { target: { value: '7' } });
    expect(localStorage.getItem('gecko-readout-digits')).toBe('7');
    expect(container.querySelector('.dso-quick-measure-bar')?.textContent).toContain('400');
  });

  it('handles non-finite values, SI rollover, extreme magnitudes, and tiny ripple precision', () => {
    expect(formatSignificant(Number.NaN, 'V', 4)).toBe('—');
    expect(formatSignificant(Number.POSITIVE_INFINITY, 'V', 4)).toBe('—');
    expect(formatSignificant(-0, 'V', 4)).toBe('0 V');

    // SI rollover at boundary
    expect(formatSignificant(999.99, 'V', 3)).toBe('1 kV');
    expect(formatSignificant(0.9999, 'V', 3)).toBe('1 V');

    // Extreme magnitudes outside SI prefix range stay plain scientific without mixed SI prefixes
    const tiny = formatSignificant(1e-22, 'A', 3);
    expect(tiny).toMatch(/e-?22\s*A$/);
    const huge = formatSignificant(1e25, 'W', 3);
    expect(huge).toMatch(/e\+?25\s*W$/);

    // Tiny ripple on 400 V DC preserves distinguishing offset digits in baseLabel and ticks
    const tickInfo = computeAxisTicks(400.1234560, 400.1234562, 5, 'V', 5);
    expect(tickInfo.baseLabel).toBeDefined();
    expect(tickInfo.baseLabel).toContain('400.123456');

    const rippleResults = {
      time: [0, 1e-3, 2e-3],
      'V(bus)': [400.1234560, 400.1234561, 400.1234562],
    };
    const { container } = render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={[
          {
            type: 0,
            name: 'SCOPE.1',
            family: 'CONTROL',
            position: [0, 0],
            orientation: 0,
            parameters: { signalNames: 'V(bus)' },
            inputLabels: ['in'],
            outputLabels: [],
          },
        ]}
        results={rippleResults}
        displayLayout="overlay"
      />,
    );
    const sel = screen.getByTestId('scope-digits-select') as HTMLSelectElement;
    fireEvent.change(sel, { target: { value: '3' } });
    const text3 = container.querySelector('.dso-quick-measure-bar')?.textContent ?? '';
    fireEvent.change(sel, { target: { value: '6' } });
    const text6 = container.querySelector('.dso-quick-measure-bar')?.textContent ?? '';
    expect(text6).not.toBe(text3);
  });
});
