import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { NativeCHeaderModal } from '../src/properties/NativeCHeaderModal';
import { emptyControlBlockConfig } from '../src/model/controlBlockConfig';

describe('NativeCHeaderModal', () => {
  it('renders C99 float default, switches to C++20 and double, and handles actions', () => {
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
    expect(screen.getByText(/typedef float FocCtrlReal;/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Copy .h' }));
    fireEvent.click(screen.getByRole('button', { name: 'Copy C99 Skeleton' }));

    fireEvent.click(screen.getByRole('button', { name: 'C++20' }));
    expect(screen.getByText(/C\+\+20 Bridge Generator — foc_ctrl_gecko\.hpp/)).toBeTruthy();
    expect(screen.getByText(/using Real = float;/)).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Copy .hpp' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Copy C++20 Bridge' })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'double' }));
    expect(screen.getByText(/using Real = double;/)).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Close' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('initializes from blockConfig and calls onChangeConfig when toggling options', () => {
    const onChangeConfig = vi.fn();
    render(
      <NativeCHeaderModal
        blockName="ctrl_mcu"
        inputLabels={['v_dc']}
        outputLabels={['d_u']}
        execMode={0}
        slowTaskMode={0}
        blockConfig={{
          ...emptyControlBlockConfig(),
          headerLanguage: 'cpp',
          headerScalarType: 'double',
        }}
        onChangeConfig={onChangeConfig}
        onClose={vi.fn()}
      />,
    );

    expect(screen.getByText(/C\+\+20 Bridge Generator — ctrl_mcu_gecko\.hpp/)).toBeTruthy();
    expect(screen.getByText(/using Real = double;/)).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'float' }));
    expect(onChangeConfig).toHaveBeenLastCalledWith(
      expect.objectContaining({ headerLanguage: 'cpp', headerScalarType: 'float' }),
    );

    fireEvent.click(screen.getByRole('button', { name: 'C99' }));
    expect(onChangeConfig).toHaveBeenLastCalledWith(
      expect.objectContaining({ headerLanguage: 'c', headerScalarType: 'float' }),
    );
  });

  it('syncs headerPath extension when toggling between C99 and C++20', () => {
    const onChangeConfig = vi.fn();
    render(
      <NativeCHeaderModal
        blockName="ctrl_mcu"
        inputLabels={['v_dc']}
        outputLabels={['d_u']}
        execMode={0}
        slowTaskMode={0}
        blockConfig={{
          ...emptyControlBlockConfig(),
          headerLanguage: 'c',
          headerScalarType: 'float',
          headerPath: 'src/ctrl_mcu_gecko.h',
        }}
        onChangeConfig={onChangeConfig}
        onClose={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'C++20' }));
    expect(onChangeConfig).toHaveBeenLastCalledWith(
      expect.objectContaining({
        headerLanguage: 'cpp',
        headerPath: 'src/ctrl_mcu_gecko.hpp',
      }),
    );

    fireEvent.click(screen.getByRole('button', { name: 'C99' }));
    expect(onChangeConfig).toHaveBeenLastCalledWith(
      expect.objectContaining({
        headerLanguage: 'c',
        headerPath: 'src/ctrl_mcu_gecko.h',
      }),
    );
  });
});
