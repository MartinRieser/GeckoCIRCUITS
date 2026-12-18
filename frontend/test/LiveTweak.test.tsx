// @vitest-environment jsdom
import { describe, expect, it, vi, afterEach, beforeEach } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { App } from '../src/App';

const fetchMock = vi.fn();
vi.stubGlobal('fetch', fetchMock);
vi.stubGlobal(
  'WebSocket',
  class {
    close() {}
    send() {}
  },
);

function jsonResponse(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: new Headers({ 'content-type': 'application/json' }),
    json: () => Promise.resolve(body),
  } as unknown as Response;
}

const mockSnapshot = {
  circuitId: 'c1',
  modelVersion: 1,
  filename: 'buck.ipes',
  dpix: 16,
  worksheetSize: '600x600',
  components: [
    {
      type: 1,
      name: 'R.1',
      family: 'LK',
      position: [10, 10],
      orientation: 502,
      parameters: { param0: 200 },
      inputLabels: [],
      outputLabels: [],
    },
  ],
  connections: [],
  graphRegisters: [],
};

beforeEach(() => {
  localStorage.clear();
  fetchMock.mockReset();
  fetchMock.mockImplementation((url: string, init?: RequestInit) => {
    if (url.endsWith('/gecko/api/health')) {
      return Promise.resolve(jsonResponse({ status: 'UP', version: '3.1.0' }));
    }
    if (url.endsWith('/circuits/catalog')) {
      return Promise.resolve(jsonResponse({ types: [] }));
    }
    if (url.endsWith('/circuits/parse')) {
      return Promise.resolve(jsonResponse({ circuitId: 'c1', status: 'loaded' }, 201));
    }
    if (url.includes('/circuits/import') || url.endsWith('/circuits')) {
      return Promise.resolve(jsonResponse({ circuitId: 'c1' }, 201));
    }
    if (url.endsWith('/circuits/c1/model')) {
      return Promise.resolve(jsonResponse(mockSnapshot));
    }
    if (url.includes('/circuits/c1/components/R.1')) {
      return Promise.resolve(
        jsonResponse({
          modelVersion: 2,
          payload: { ...mockSnapshot.components[0], parameters: { param0: 500 } },
        }),
      );
    }
    if (url.endsWith('/simulations') && init?.method === 'POST') {
      return Promise.resolve(jsonResponse({ simulationId: 's1', status: 'COMPLETED' }, 200));
    }
    if (url.endsWith('/simulations/s1/results')) {
      return Promise.resolve(jsonResponse({ time: [0, 1e-3] }, 200));
    }
    if (url.endsWith('/simulations/s1')) {
      return Promise.resolve(jsonResponse({ simulationId: 's1', status: 'COMPLETED' }, 200));
    }
    return Promise.resolve(jsonResponse({}, 200));
  });
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

async function flushMicrotasks() {
  await act(async () => {
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
  });
}

describe('Live Tweak Auto-Resimulation Mode (App integration)', () => {
  it('persists toggle in localStorage, debounces real App parameter edits, and cancels when toggled off', async () => {
    render(<App />);

    const toggle = screen.getByTestId('live-tweak-toggle') as HTMLButtonElement;
    await waitFor(() => {
      expect(toggle.disabled).toBe(false);
      expect(document.querySelector('g.component[data-name="R.1"]')).not.toBeNull();
    });
    expect(toggle.getAttribute('aria-pressed')).toBe('false');

    // Enable Live Tweak -> persists to localStorage
    fireEvent.click(toggle);
    expect(toggle.getAttribute('aria-pressed')).toBe('true');
    expect(localStorage.getItem('gecko-live-tweak')).toBe('true');

    // Select R.1 so PropertiesPanel displays param0
    const compGroup = document.querySelector('g.component[data-name="R.1"]')!;
    fireEvent.mouseDown(compGroup, { button: 0 });
    const input = screen.getByDisplayValue('200') as HTMLInputElement;
    input.focus();

    vi.useFakeTimers();

    // Tweak param0 via ArrowUp (200 -> 500)
    fireEvent.keyDown(input, { key: 'ArrowUp' });

    const countSimPosts = () =>
      fetchMock.mock.calls.filter(
        ([u, init]) =>
          String(u).endsWith('/simulations') && (init as RequestInit | undefined)?.method === 'POST',
      ).length;

    expect(countSimPosts()).toBe(0);

    await act(async () => {
      vi.advanceTimersByTime(260);
    });
    await flushMicrotasks();

    expect(countSimPosts()).toBe(1);

    // Toggling Live Tweak OFF within 250ms cancels any pending re-run
    fireEvent.keyDown(input, { key: 'ArrowUp' });
    fireEvent.click(toggle);
    expect(localStorage.getItem('gecko-live-tweak')).toBe('false');

    await act(async () => {
      vi.advanceTimersByTime(300);
    });
    await flushMicrotasks();
    expect(countSimPosts()).toBe(1);
  });
});
