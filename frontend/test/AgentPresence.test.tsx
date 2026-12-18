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
  it('records external WebSocket mutations, extracts camelCase targets, caps 50-entry buffer, and clears highlights on targetless undo', () => {
    vi.useFakeTimers();
    const { result } = renderHook(() => useAgentActivity());

    act(() => {
      for (let i = 1; i <= 55; i++) {
        result.current.recordExternalChange({
          circuitId: 'c1',
          modelVersion: i,
          operation: i === 55 ? 'setNodeLabel' : 'patchComponent',
          payload: i === 55 ? { component: 'V.1' } : { name: `L.${i}` },
        });
      }
    });

    expect(result.current.isActive).toBe(true);
    expect(result.current.entries.length).toBe(50);
    expect(result.current.entries[0].summary).toContain('V.1');
    expect(result.current.highlightedComponents).toEqual(['V.1']);

    // Targetless edit clears stale highlights
    act(() => {
      result.current.recordExternalChange({
        circuitId: 'c1',
        modelVersion: 56,
        operation: 'undo',
        payload: {},
      });
    });
    expect(result.current.highlightedComponents).toEqual([]);

    act(() => {
      vi.advanceTimersByTime(10500);
    });
    expect(result.current.isActive).toBe(false);
    expect(result.current.entries.length).toBe(50);

    act(() => {
      result.current.clearLog();
    });
    expect(result.current.entries).toEqual([]);
  });

  it('renders AgentPresenceBar banner, expands Activity Log, locates component, and provides reopen pill after dismiss', () => {
    const onDismiss = vi.fn();
    const onClearLog = vi.fn();
    const onLocate = vi.fn();
    const entries = [
      {
        id: '1',
        timestamp: '12:00:00',
        operation: 'setParameter',
        summary: 'setParameter: R.1',
        targets: ['R.1'],
        modelVersion: 4,
      },
    ];

    const { rerender } = render(
      <AgentPresenceBar
        isActive
        latestEntry={entries[0]}
        entries={entries}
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

    // After auto-idle/dismiss while entries exist, reopen pill remains accessible
    rerender(
      <AgentPresenceBar
        isActive={false}
        latestEntry={entries[0]}
        entries={entries}
        onDismiss={onDismiss}
        onClearLog={onClearLog}
        onLocateComponent={onLocate}
      />,
    );
    fireEvent.click(screen.getByTestId('agent-activity-reopen'));
    expect(screen.getByTestId('agent-activity-popover')).toBeTruthy();
  });

  it('renders purple pulse box around AI-modified components on the schematic', () => {
    const { container } = render(<SheetHighlightHarness aiHighlightedComponents={['R.1']} />);
    expect(container.querySelectorAll('.ai-edit-pulse-box').length).toBeGreaterThan(0);
  });
});
