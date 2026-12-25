import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { FemFluxMapModal } from '../src/properties/FemFluxMapModal';
import { NativeCHeaderModal } from '../src/properties/NativeCHeaderModal';

describe('Phase 6 Tooling Modals', () => {
  it('renders FemFluxMapModal, disables Apply on invalid CSV, and emits canonical CSV', () => {
    const onApply = vi.fn();
    const onClose = vi.fn();
    const { container } = render(
      <FemFluxMapModal initialCsv="" onApply={onApply} onClose={onClose} />,
    );
    expect(screen.getByTestId('fem-flux-modal')).toBeTruthy();
    expect(container.querySelectorAll('svg').length).toBe(2);

    const textarea = container.querySelector('textarea')!;
    fireEvent.change(textarea, { target: { value: '' } });
    const applyBtn = screen.getByRole('button', { name: 'Apply LUT to Motor' }) as HTMLButtonElement;
    expect(applyBtn.disabled).toBe(true);

    fireEvent.click(screen.getByRole('button', { name: 'Load Sample IPMSM' }));
    expect(applyBtn.disabled).toBe(false);
    fireEvent.click(applyBtn);
    expect(onApply).toHaveBeenCalledTimes(1);
    expect(onApply.mock.calls[0][0]).toContain('id,iq,psi_d,psi_q');
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('renders NativeCHeaderModal with macros and handles action buttons', () => {
    const onClose = vi.fn();
    render(
      <NativeCHeaderModal
        blockName="foc_ctrl"
        inputLabels={['ia', 'ib', 'trig']}
        outputLabels={['du', 'dv', 'dw']}
        execMode={2}
        slowTaskMode={1}
        onClose={onClose}
      />,
    );
    expect(screen.getByTestId('nativec-header-modal')).toBeTruthy();
    expect(screen.getByText(/GECKO_TRIGGER_IN_INDEX/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Copy .h' }));
    fireEvent.click(screen.getByRole('button', { name: 'Copy C99 Skeleton' }));
    fireEvent.click(screen.getByRole('button', { name: 'Close' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
