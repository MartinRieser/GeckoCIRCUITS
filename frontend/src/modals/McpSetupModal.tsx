/**
 * Connect AI (MCP) Setup Modal: generates ready-to-paste MCP server configuration
 * snippets for Antigravity, Claude Code, Cursor, and VS Code using either the
 * bundled Java JAR or the Python workspace launcher.
 */
import { useEffect, useMemo, useState } from 'react';

type ClientId = 'antigravity' | 'claude' | 'cursor' | 'vscode';
type LauncherMode = 'java' | 'python';

/** Props for the {@link McpSetupModal} client configuration dialog. */
export interface McpSetupModalProps {
  /** Whether the modal is currently displayed. */
  isOpen: boolean;
  /** Callback invoked when the user closes the modal. */
  onClose: () => void;
}

const CLIENTS: { id: ClientId; label: string; hint: string }[] = [
  { id: 'antigravity', label: 'Antigravity', hint: 'Add to .agents/mcp_config.json or ~/.gemini/config/mcp_config.json' },
  { id: 'claude', label: 'Claude Code', hint: 'Run the CLI command or add to .mcp.json / claude_desktop_config.json' },
  { id: 'cursor', label: 'Cursor', hint: 'Add to .cursor/mcp.json' },
  { id: 'vscode', label: 'VS Code', hint: 'Add to .vscode/settings.json (Copilot Agent Mode)' },
];

/**
 * Generates copy-ready MCP server configuration snippets for Antigravity,
 * Claude Code, Cursor, and VS Code using either the bundled Java JAR or
 * the Python workspace launcher.
 */
export function McpSetupModal({ isOpen, onClose }: McpSetupModalProps) {
  const [client, setClient] = useState<ClientId>('antigravity');
  const [mode, setMode] = useState<LauncherMode>('java');
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    if (!isOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isOpen, onClose]);

  const snippet = useMemo(() => {
    const command = mode === 'java' ? 'java' : 'python';
    const args =
      mode === 'java'
        ? ['-jar', 'backend/gecko-mcp/target/gecko-mcp.jar', 'mcp']
        : ['scripts/desktop/launch-mcp.py'];

    if (client === 'claude' && mode === 'java') {
      return `claude mcp add gecko-circuits -- java -jar backend/gecko-mcp/target/gecko-mcp.jar mcp`;
    }
    if (client === 'claude' && mode === 'python') {
      return `claude mcp add gecko-circuits -- python scripts/desktop/launch-mcp.py`;
    }
    if (client === 'vscode') {
      return JSON.stringify(
        {
          'github.copilot.chat.mcp.servers': {
            'gecko-circuits': { command, args },
          },
        },
        null,
        2,
      );
    }
    return JSON.stringify(
      {
        mcpServers: {
          'gecko-circuits': { command, args },
        },
      },
      null,
      2,
    );
  }, [client, mode]);

  if (!isOpen) return null;

  const activeClient = CLIENTS.find((c) => c.id === client)!;

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(snippet);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      setCopied(false);
    }
  };

  return (
    <div
      className="modal-backdrop"
      onClick={onClose}
      role="presentation"
    >
      <div
        className="modal-card mcp-setup-modal"
        data-testid="mcp-setup-modal"
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-labelledby="mcp-setup-title"
      >
        <div className="modal-header">
          <div className="modal-title-group">
            <h2 id="mcp-setup-title" className="modal-title">Connect AI (MCP)</h2>
          </div>
          <button type="button" className="modal-close-btn" onClick={onClose} aria-label="Close">
            ✕
          </button>
        </div>

        <div className="calc-tabs" role="tablist">
          {CLIENTS.map((c) => (
            <button
              key={c.id}
              type="button"
              role="tab"
              aria-selected={client === c.id}
              data-testid={`mcp-tab-${c.id}`}
              className={`calc-tab${client === c.id ? ' active' : ''}`}
              onClick={() => setClient(c.id)}
            >
              {c.label}
            </button>
          ))}
        </div>

        <div className="modal-body mcp-setup-body">
          <div className="mcp-launcher-row">
            <span className="modal-field-label">Launcher:</span>
            <button
              type="button"
              data-testid="mcp-mode-java"
              className={`calc-tab${mode === 'java' ? ' active' : ''}`}
              onClick={() => setMode('java')}
            >
              Bundled Java JAR
            </button>
            <button
              type="button"
              data-testid="mcp-mode-python"
              className={`calc-tab${mode === 'python' ? ' active' : ''}`}
              onClick={() => setMode('python')}
            >
              Python Launcher
            </button>
          </div>
          <p className="modal-field-hint">{activeClient.hint}</p>
          <pre className="mcp-config-pre" data-testid="mcp-config-snippet">{snippet}</pre>
          <p className="modal-field-hint">
            Tip: Run <code>java -jar gecko-mcp.jar tools</code> to list all registered MCP tools, resources, and prompts.
            Press <strong>Pause AI</strong> (or <strong>Esc</strong> during an active edit) to lock out external edits.
          </p>
        </div>

        <div className="modal-footer">
          <button
            type="button"
            className="modal-btn primary"
            data-testid="mcp-copy-config-btn"
            onClick={() => void handleCopy()}
          >
            {copied ? 'Copied!' : 'Copy Config'}
          </button>
          <button type="button" className="modal-btn secondary" onClick={onClose}>
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
