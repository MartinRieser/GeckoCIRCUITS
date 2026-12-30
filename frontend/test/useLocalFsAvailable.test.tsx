import { act, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { probeLocalFsBridge, resetLocalFsCacheForTests } from '../src/desktop';
import { useLocalFsAvailable } from '../src/hooks/useLocalFsAvailable';

function ProbeConsumer() {
  const available = useLocalFsAvailable();
  return <div data-testid="status">{available ? 'available' : 'unavailable'}</div>;
}

describe('useLocalFsAvailable', () => {
  afterEach(() => {
    resetLocalFsCacheForTests();
    vi.restoreAllMocks();
  });

  it('reacts to probeLocalFsBridge and preserves subscription across resetLocalFsCacheForTests', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(
      async () => new Response(JSON.stringify({ available: true }), { status: 200 }),
    );

    render(<ProbeConsumer />);
    expect(screen.getByTestId('status').textContent).toBe('unavailable');

    await act(async () => {
      await probeLocalFsBridge();
    });
    expect(screen.getByTestId('status').textContent).toBe('available');

    act(() => {
      resetLocalFsCacheForTests();
    });
    expect(screen.getByTestId('status').textContent).toBe('unavailable');

    // Subscription must still be live after reset
    await act(async () => {
      await probeLocalFsBridge();
    });
    expect(screen.getByTestId('status').textContent).toBe('available');
  });
});
