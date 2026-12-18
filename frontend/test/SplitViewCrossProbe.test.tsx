// @vitest-environment jsdom
import { useReducer } from 'react';
import { describe, expect, it, vi, afterEach, beforeEach } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { Sheet, type SheetActions } from '../src/canvas/Sheet';
import { editorReducer, initialState } from '../src/model/store';
import type { EditorSnapshot } from '../src/model/types';
import { App } from '../src/App';
import { resolveShortcut } from '../src/model/keybindings';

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

const snapshot: EditorSnapshot = {
  circuitId: 'c1',
  modelVersion: 0,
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
      parameters: { R: 10 },
      inputLabels: [],
      outputLabels: [],
    },
  ],
  connections: [
    {
      index: 0,
      type: 'LK',
      label: 'v_out',
      points: [
        [6, 10],
        [9, 10],
      ],
    },
  ],
  graphRegisters: [
    {
      id: 'reg1',
      name: 'Osci 1',
      numGraphs: 1,
      signals: ['V(v_in)'],
      signalGraphs: { 'V(v_in)': 1 },
      hiddenSignals: [],
      yScaleMode: 'auto',
      cursorsEnabled: false,
    },
  ],
};

function makeActions(): SheetActions {
  return {
    placeGhost: vi.fn(),
    finishWire: vi.fn(),
    commitMove: vi.fn(),
    labelWire: vi.fn(),
    addSignalToScope: vi.fn(),
    removeSignalFromScope: vi.fn(),
    setSelectMode: vi.fn(),
  };
}

function SheetHarness({
  actions,
  highlightedComponent,
  highlightedNet,
}: {
  actions: SheetActions;
  highlightedComponent?: string | null;
  highlightedNet?: string | null;
}) {
  const [state, dispatch] = useReducer(editorReducer, initialState, (init) =>
    editorReducer(init, { type: 'SNAPSHOT', snapshot }),
  );
  return (
    <Sheet
      state={state}
      dispatch={dispatch}
      actions={actions}
      highlightedComponent={highlightedComponent}
      highlightedNet={highlightedNet}
    />
  );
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

afterEach(cleanup);

describe('Split View & Alt+Click Cross-Probing', () => {
  it('resolves Alt+S (including macOS Option+S special key with e.code) to toggle-split-view', () => {
    expect(resolveShortcut({ key: 's', altKey: true }, 'idle', false)).toBe('toggle-split-view');
    expect(resolveShortcut({ key: 'ß', code: 'KeyS', altKey: true }, 'idle', false)).toBe(
      'toggle-split-view',
    );
  });

  it('toggles Split View via button and Alt+S and keeps both Schematic and Scope visible', () => {
    render(<App />);
    const toggleBtn = screen.getByTestId('split-view-toggle');
    expect(toggleBtn.getAttribute('aria-pressed')).toBe('false');
    expect(screen.queryByTestId('split-resizer')).toBeNull();

    fireEvent.click(toggleBtn);
    expect(toggleBtn.getAttribute('aria-pressed')).toBe('true');
    expect(screen.getByTestId('split-resizer')).toBeTruthy();
    expect(localStorage.getItem('gecko-split-view')).toBe('true');

    // Both panes should be display: flex in split mode
    const panes = Array.from(document.querySelectorAll('.workspace-tab-pane')) as HTMLElement[];
    expect(panes[0].style.display).toBe('flex');
    expect(panes[1].style.display).toBe('flex');

    // Alt+S toggles split view off
    fireEvent.keyDown(window, { key: 's', altKey: true });
    expect(toggleBtn.getAttribute('aria-pressed')).toBe('false');
    expect(screen.queryByTestId('split-resizer')).toBeNull();

    // Keyboard resize persists split ratio
    fireEvent.click(toggleBtn);
    const resizer = screen.getByTestId('split-resizer');
    fireEvent.keyDown(resizer, { key: 'ArrowDown' });
    expect(localStorage.getItem('gecko-split-ratio')).toBe('0.6');
  });

  it('Alt+Click on a wire and component cross-probes and toggles removal when already probed', () => {
    const actions = makeActions();
    const { container } = render(<SheetHarness actions={actions} />);

    const wireHit = container.querySelector('polyline.wire-hit')!;
    fireEvent.mouseDown(wireHit, { button: 0, altKey: true });
    expect(actions.addSignalToScope).toHaveBeenCalledWith('V(v_out)', 1);

    const compGroup = container.querySelector('g.component[data-name="R.1"]')!;
    fireEvent.mouseDown(compGroup, { button: 0, altKey: true });
    expect(actions.addSignalToScope).toHaveBeenCalledWith('I(R.1)', 2);

    // Already-probed signal ('V(v_in)' is in snapshot.graphRegisters[0].signals) is removed on Alt+Click
    const probedSnapshot: EditorSnapshot = {
      ...snapshot,
      connections: [
        {
          index: 0,
          type: 'LK',
          label: 'v_in',
          points: [
            [6, 10],
            [9, 10],
          ],
        },
      ],
    };
    cleanup();
    function ProbedHarness() {
      const [state, dispatch] = useReducer(editorReducer, initialState, (init) =>
        editorReducer(init, { type: 'SNAPSHOT', snapshot: probedSnapshot }),
      );
      return <Sheet state={state} dispatch={dispatch} actions={actions} />;
    }
    const { container: c2 } = render(<ProbedHarness />);
    fireEvent.mouseDown(c2.querySelector('polyline.wire-hit')!, { button: 0, altKey: true });
    expect(actions.removeSignalFromScope).toHaveBeenCalledWith('V(v_in)');
  });

  it('highlights component and net when hovered from scope', () => {
    const actions = makeActions();
    const { container } = render(
      <SheetHarness actions={actions} highlightedComponent="R.1" highlightedNet="v_out" />,
    );

    expect(container.querySelector('g.component.scope-highlighted')).toBeTruthy();
    expect(container.querySelector('rect.scope-highlight-box')).toBeTruthy();
    expect(container.querySelector('polyline.wire.net-highlighted')).toBeTruthy();
  });
});
