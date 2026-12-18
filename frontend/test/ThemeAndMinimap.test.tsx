// @vitest-environment jsdom
import { useReducer } from 'react';
import { describe, expect, it, vi, afterEach, beforeEach } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { App } from '../src/App';
import { Sheet, type SheetActions } from '../src/canvas/Sheet';
import { Palette } from '../src/palette/Palette';
import { editorReducer, initialState } from '../src/model/store';
import { LkComponentType } from '../src/model/constants';
import { isLightTheme, nextTheme } from '../src/model/theme';
import type { CatalogEntry, EditorSnapshot } from '../src/model/types';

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
  document.documentElement.removeAttribute('data-theme');
  document.documentElement.removeAttribute('data-ground');
  document.documentElement.style.fontSize = '';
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

describe('Themes, UI Zoom, Minimap & Grouped Palette', () => {
  it('cycles all 5 calibrated themes and checks light/dark ground', () => {
    expect(nextTheme('dark')).toBe('graphite');
    expect(nextTheme('graphite')).toBe('slate');
    expect(nextTheme('slate')).toBe('gray');
    expect(nextTheme('gray')).toBe('light');
    expect(nextTheme('light')).toBe('dark');
    expect(isLightTheme('gray')).toBe(true);
    expect(isLightTheme('slate')).toBe(false);
  });

  it('switches themes and UI zoom via View Menu and Ctrl+Shift+L', () => {
    render(<App />);

    fireEvent.click(screen.getByTestId('view-menu-btn'));
    expect(screen.getByTestId('view-menu-dropdown')).toBeTruthy();

    fireEvent.click(screen.getByTestId('view-theme-slate'));
    expect(document.documentElement.getAttribute('data-theme')).toBe('slate');
    expect(document.documentElement.getAttribute('data-ground')).toBe('dark');

    fireEvent.click(screen.getByTestId('view-zoom-inc'));
    expect(screen.getByTestId('view-zoom-readout').textContent).toBe('110%');
    expect(localStorage.getItem('gecko-ui-zoom')).toBe('110');
    expect(document.documentElement.style.getPropertyValue('--ui-scale')).toBe('1.1');

    // Ctrl+Shift+L cycles slate -> gray (light ground)
    fireEvent.keyDown(window, { key: 'L', ctrlKey: true, shiftKey: true });
    expect(document.documentElement.getAttribute('data-theme')).toBe('gray');
    expect(document.documentElement.getAttribute('data-ground')).toBe('light');
  });

  it('renders interactive Minimap on populated Sheet and pans viewport on click', () => {
    const snapshot: EditorSnapshot = {
      circuitId: 'c1',
      modelVersion: 0,
      filename: 'test.ipes',
      dpix: 16,
      worksheetSize: '600x600',
      components: [
        {
          type: LkComponentType.RESISTOR,
          name: 'R.1',
          family: 'LK',
          position: [10, 10],
          orientation: 502,
          parameters: {},
          inputLabels: [],
          outputLabels: [],
        },
      ],
      connections: [],
    };
    const actions: SheetActions = {
      placeGhost: vi.fn(),
      finishWire: vi.fn(),
      commitMove: vi.fn(),
    };
    function Harness() {
      const [state, dispatch] = useReducer(editorReducer, initialState, (init) =>
        editorReducer(init, { type: 'SNAPSHOT', snapshot }),
      );
      return <Sheet state={state} dispatch={dispatch} actions={actions} />;
    }

    const { container } = render(<Harness />);
    const viewport = container.querySelector('.canvas-viewport') as HTMLElement;
    const beforeTransform = viewport.style.transform;

    const minimap = screen.getByTestId('canvas-minimap');
    const svg = minimap.querySelector('svg')!;
    fireEvent.mouseDown(svg, { button: 0, clientX: 40, clientY: 30 });
    fireEvent.mouseUp(window);
    expect(minimap.querySelector('.minimap-viewport-rect')).toBeTruthy();
    expect(viewport.style.transform).not.toBe(beforeTransform);
  });

  it('groups Palette entries by category and records Recent parts when armed', () => {
    const catalog: CatalogEntry[] = [
      { type: LkComponentType.RESISTOR, name: 'LK_R', family: 'LK' },
      { type: LkComponentType.CAPACITOR, name: 'LK_C', family: 'LK' },
    ];
    const onArm = vi.fn();
    render(<Palette catalog={catalog} onArm={onArm} />);

    expect(screen.getByTestId('palette-group-passives')).toBeTruthy();
    fireEvent.click(screen.getByText('Resistor').closest('button')!);
    expect(onArm).toHaveBeenCalledTimes(1);
    expect(screen.getByTestId('palette-recent-strip')).toBeTruthy();
  });
});
