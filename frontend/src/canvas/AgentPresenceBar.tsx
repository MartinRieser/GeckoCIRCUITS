/**
 * Purple-accented "AI Presence" banner & expandable Activity Log popover shown
 * when an external MCP / REST client mutates the active schematic.
 */
import { useState } from 'react';
import type { AgentActivityEntry } from '../hooks/useAgentActivity';

export interface AgentPresenceBarProps {
  isActive: boolean;
  latestEntry: AgentActivityEntry | null;
  entries: AgentActivityEntry[];
  onDismiss: () => void;
  onClearLog: () => void;
  onLocateComponent?: (name: string) => void;
}

export function AgentPresenceBar({
  isActive,
  latestEntry,
  entries,
  onDismiss,
  onClearLog,
  onLocateComponent,
}: AgentPresenceBarProps) {
  const [logOpen, setLogOpen] = useState(false);

  if (!isActive || !latestEntry) return null;

  return (
    <div className="agent-presence-wrap" data-testid="agent-presence-bar">
      <div className="agent-presence-banner">
        <span className="agent-presence-dot" />
        <span className="agent-presence-who">AI / External Edit</span>
        <span className="agent-presence-summary">{latestEntry.summary}</span>
        <span className="agent-presence-version">v{latestEntry.modelVersion}</span>
        <div className="agent-presence-actions">
          <button
            type="button"
            className="agent-presence-btn"
            data-testid="agent-activity-toggle"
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

      {logOpen && (
        <div className="agent-activity-popover" data-testid="agent-activity-popover">
          <div className="agent-activity-header">
            <span>Recent External / MCP Edits</span>
            <button type="button" className="agent-presence-btn" onClick={onClearLog}>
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
