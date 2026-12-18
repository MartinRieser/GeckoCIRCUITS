// @vitest-environment jsdom
import { useReducer } from 'react';
import { describe, expect, it, afterEach, vi } from 'vitest';
import { act, cleanup, fireEvent, render, renderHook, screen } from '@testing-library/react';
import { useAgentActivity } from '../src/hooks/useAgentActivity';
import { AgentPresenceBar } from '../src/canvas/AgentPresenceBar';
import { Sheet, type SheetActions } from '../src/canvas/Sheet';
import { editorReducer, initialState } from '../src/model/store';
import type { EditorSnapshot } from '../src/model/types';

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

const snapshot: EditorSnapshot = {
  circuitId: 'c1',
  modelVersion: 1,
  filename: 'test.ipes',
  dpix: 16,
  worksheetSize: '600x600',
  components: [
    {
      type: 1,
      name: 'R.1',
      family: 'LK',
      position: [10, 10],
      orientation: 502,
      parameters: { param0: 100 },
      inputLabels: [],
      outputLabels: [],
    },
  ],
  connections: [],
  graphRegisters: [],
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

function SheetHighlightHarness({ aiHighlightedComponents }: { aiHighlightedComponents: string[] }) {
  const [state, dispatch] = useReducer(editorReducer, initialState, (s) =>
    editorReducer(s, { type: 'SNAPSHOT', snapshot }),
  );
  return (
    <Sheet
      state={state}
      dispatch={dispatch}
      actions={makeActions()}
      aiHighlightedComponents={aiHighlightedComponents}
    />
  );
}

describe('AI / External Agent Presence & Activity Log', () => {
  it('records external WebSocket mutations, caps ring buffer, and auto-idles', () => {
    vi.useFakeTimers();
    const { result } = renderHook(() => useAgentActivity());

    act(() => {
      result.current.recordExternalChange({
        circuitId: 'c1',
        modelVersion: 2,
        operation: 'patch_component',
        payload: { name: 'L.1' },
      });
    });

    expect(result.current.isActive).toBe(true);
    expect(result.current.highlightedComponents).toEqual(['L.1']);
    expect(result.current.entries[0].summary).toContain('L.1');

    act(() => {
      vi.advanceTimersByTime(10500);
    });
    expect(result.current.isActive).toBe(false);
    expect(result.current.highlightedComponents).toEqual([]);
    expect(result.current.entries.length).toBe(1);

    act(() => {
      result.current.clearLog();
    });
    expect(result.current.entries).toEqual([]);
  });

  it('renders AgentPresenceBar banner, expands Activity Log, and locates target component', () => {
    const onDismiss = vi.fn();
    const onClearLog = vi.fn();
    const onLocate = vi.fn();

    render(
      <AgentPresenceBar
        isActive
        latestEntry={{
          id: '1',
          timestamp: '12:00:00',
          operation: 'set_parameter',
          summary: 'set_parameter: R.1',
          targets: ['R.1'],
          modelVersion: 4,
        }}
        entries={[
          {
            id: '1',
            timestamp: '12:00:00',
            operation: 'set_parameter',
            summary: 'set_parameter: R.1',
            targets: ['R.1'],
            modelVersion: 4,
          },
        ]}
        onDismiss={onDismiss}
        onClearLog={onClearLog}
        onLocateComponent={onLocate}
      />,
    );

    expect(screen.getByTestId('agent-presence-bar')).toBeTruthy();
    fireEvent.click(screen.getByTestId('agent-activity-toggle'));
    expect(screen.getByTestId('agent-activity-popover')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Locate' }));
    expect(onLocate).toHaveBeenCalledWith('R.1');

    fireEvent.click(screen.getByTestId('agent-presence-dismiss'));
    expect(onDismiss).toHaveBeenCalled();
  });

  it('renders purple pulse box around AI-modified components on the schematic', () => {
    const { container } = render(<SheetHighlightHarness aiHighlightedComponents={['R.1']} />);
    expect(container.querySelectorAll('.ai-edit-pulse-box').length).toBeGreaterThan(0);
  });
});
