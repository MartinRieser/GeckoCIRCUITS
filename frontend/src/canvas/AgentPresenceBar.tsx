/**
 * Purple-accented "AI Presence" banner & expandable Activity Log popover shown
 * when an external MCP / REST client mutates the active schematic.
 */
import { useEffect, useRef, useState } from 'react';
import type { AgentActivityEntry } from '../hooks/useAgentActivity';

/** Props for the live AI / external edit presence banner and activity log popover. */
export interface AgentPresenceBarProps {
  /** Whether an external edit arrived recently (auto-idles after 10 s). */
  isActive: boolean;
  /** Most recent external edit entry, or null when the log is empty. */
  latestEntry: AgentActivityEntry | null;
  /** Bounded ring-buffer of external edits (newest first). */
  entries: AgentActivityEntry[];
  /** Dismisses the active banner and clears temporary canvas pulse highlights. */
  onDismiss: () => void;
  /** Clears all recorded activity entries and closes the log. */
  onClearLog: () => void;
  /** Optional callback to select and center a component from the log. */
  onLocateComponent?: (name: string) => void;
}

/**
 * Floating presence banner and expandable Activity Log popover for external / MCP edits.
 * Collapses to a compact reopen pill after idle timeout or dismissal while entries remain.
 */
export function AgentPresenceBar({
  isActive,
  latestEntry,
  entries,
  onDismiss,
  onClearLog,
  onLocateComponent,
}: AgentPresenceBarProps) {
  const [logOpen, setLogOpen] = useState(false);
  const wrapRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!isActive && entries.length === 0) {
      setLogOpen(false);
    }
  }, [isActive, entries.length]);

  useEffect(() => {
    if (!logOpen) return;
    const onPointerDown = (e: MouseEvent) => {
      if (wrapRef.current && !wrapRef.current.contains(e.target as Node)) {
        setLogOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        setLogOpen(false);
      }
    };
    window.addEventListener('mousedown', onPointerDown);
    window.addEventListener('keydown', onKeyDown, true);
    return () => {
      window.removeEventListener('mousedown', onPointerDown);
      window.removeEventListener('keydown', onKeyDown, true);
    };
  }, [logOpen]);

  if (entries.length === 0 || !latestEntry) return null;

  return (
    <div ref={wrapRef} className="agent-presence-wrap" data-testid="agent-presence-bar">
      {isActive ? (
        <div className="agent-presence-banner" role="status" aria-live="polite">
          <span className="agent-presence-dot" />
          <span className="agent-presence-who">AI / External Edit</span>
          <span className="agent-presence-summary">{latestEntry.summary}</span>
          <span className="agent-presence-version">v{latestEntry.modelVersion}</span>
          <div className="agent-presence-actions">
            <button
              type="button"
              className="agent-presence-btn"
              data-testid="agent-activity-toggle"
              aria-expanded={logOpen}
              onClick={() => setLogOpen((p) => !p)}
            >
              Activity ({entries.length})
            </button>
            <button
              type="button"
              className="agent-presence-btn"
              data-testid="agent-presence-dismiss"
              onClick={() => {
                setLogOpen(false);
                onDismiss();
              }}
            >
              Dismiss
            </button>
          </div>
        </div>
      ) : (
        <button
          type="button"
          className="agent-presence-pill"
          data-testid="agent-activity-reopen"
          aria-expanded={logOpen}
          title="Show recent AI / external edits"
          onClick={() => setLogOpen((p) => !p)}
        >
          <span className="agent-presence-dot" />
          AI Log ({entries.length})
        </button>
      )}

      {logOpen && (
        <div className="agent-activity-popover" data-testid="agent-activity-popover" role="region" aria-label="Recent external edits">
          <div className="agent-activity-header">
            <span>Recent External / MCP Edits</span>
            <button
              type="button"
              className="agent-presence-btn"
              onClick={() => {
                setLogOpen(false);
                onClearLog();
              }}
            >
              Clear
            </button>
          </div>
          <div className="agent-activity-list">
            {entries.map((item) => (
              <div key={item.id} className="agent-activity-row">
                <span className="agent-activity-time">{item.timestamp}</span>
                <span className="agent-activity-msg">{item.summary}</span>
                {item.targets[0] && onLocateComponent && (
                  <button
                    type="button"
                    className="agent-activity-locate"
                    onClick={() => onLocateComponent(item.targets[0])}
                  >
                    Locate
                  </button>
                )}
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
