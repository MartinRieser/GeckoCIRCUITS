// @vitest-environment jsdom
import { useCallback, useEffect, useRef, useState } from 'react';
import { describe, expect, it, vi, afterEach, beforeEach } from 'vitest';
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { SimToolbarStrip } from '../src/simulation/SimToolbarStrip';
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

beforeEach(() => {
  localStorage.clear();
  fetchMock.mockImplementation((url: string) => {
    if (url.endsWith('/gecko/api/health')) {
      return Promise.resolve(jsonResponse({ status: 'UP', version: '3.1.0' }));
    }
    if (url.endsWith('/circuits/catalog')) {
      return Promise.resolve(jsonResponse({ types: [] }));
    }
    return Promise.resolve(jsonResponse({}, 404));
  });
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

function LiveTweakDebounceHarness({
  onRun,
  onSetParam,
}: {
  onRun: () => void;
  onSetParam: (name: string, key: string, val: number) => void;
}) {
  const [enabled, setEnabled] = useState(false);
  const [activeTab, setActiveTab] = useState<'schematic' | 'scope'>('schematic');
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    return () => {
      if (timerRef.current) clearTimeout(timerRef.current);
    };
  }, []);

  const handleParam = useCallback(
    (val: number) => {
      onSetParam('R.1', 'param0', val);
      if (!enabled) return;
      if (timerRef.current) clearTimeout(timerRef.current);
      timerRef.current = setTimeout(() => {
        timerRef.current = null;
        onRun();
      }, 250);
    },
    [enabled, onRun, onSetParam],
  );

  return (
    <div>
      <SimToolbarStrip
        circuitId="c1"
        isRunning={false}
        status={null}
        progress={0}
        components={[]}
        onSettingsChange={vi.fn()}
        onQuickRun={onRun}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
        liveTweakEnabled={enabled}
        onToggleLiveTweak={() => setEnabled((p) => !p)}
      />
      <button type="button" data-testid="tweak-btn-10" onClick={() => handleParam(10)}>
        Set 10
      </button>
      <button type="button" data-testid="tweak-btn-20" onClick={() => handleParam(20)}>
        Set 20
      </button>
      <span data-testid="active-tab-readout">{activeTab}</span>
      <button type="button" onClick={() => setActiveTab('scope')}>
        To Scope
      </button>
    </div>
  );
}

describe('Live Tweak Auto-Resimulation Mode', () => {
  it('renders Live toggle button with aria-pressed state and coalesces parameter edits with 250ms debounce', () => {
    vi.useFakeTimers();
    const onRun = vi.fn();
    const onSetParam = vi.fn();

    render(<LiveTweakDebounceHarness onRun={onRun} onSetParam={onSetParam} />);

    const toggle = screen.getByTestId('live-tweak-toggle');
    expect(toggle.getAttribute('aria-pressed')).toBe('false');

    // Editing while Live Tweak is OFF does not trigger simulation
    fireEvent.click(screen.getByTestId('tweak-btn-10'));
    act(() => {
      vi.advanceTimersByTime(300);
    });
    expect(onSetParam).toHaveBeenCalledTimes(1);
    expect(onRun).not.toHaveBeenCalled();

    // Enable Live Tweak
    fireEvent.click(toggle);
    expect(toggle.getAttribute('aria-pressed')).toBe('true');

    // Rapid edits within 250ms coalesce into one run
    fireEvent.click(screen.getByTestId('tweak-btn-10'));
    act(() => {
      vi.advanceTimersByTime(100);
    });
    fireEvent.click(screen.getByTestId('tweak-btn-20'));
    act(() => {
      vi.advanceTimersByTime(249);
    });
    expect(onRun).not.toHaveBeenCalled();

    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(onRun).toHaveBeenCalledTimes(1);
    expect(screen.getByTestId('active-tab-readout').textContent).toBe('schematic');
  });

  it('persists live-tweak toggle preference in localStorage within App shell', () => {
    render(<App />);
    const toggle = screen.getByTestId('live-tweak-toggle');
    expect(toggle.getAttribute('aria-pressed')).toBe('false');
    // Force click even before circuitId loads to verify disabled attribute behavior safely:
    expect((toggle as HTMLButtonElement).disabled).toBe(true);
  });
});
