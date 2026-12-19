// @vitest-environment jsdom
import { describe, expect, it, afterEach, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { McpSetupModal } from '../src/modals/McpSetupModal';
import { AgentPresenceBar } from '../src/canvas/AgentPresenceBar';

afterEach(cleanup);

describe('McpSetupModal & AI Pause Lock', () => {
  it('generates MCP config snippets for clients, copies snippet, and switches between Java JAR and Python launcher', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    });

    const onClose = vi.fn();
    render(<McpSetupModal isOpen onClose={onClose} />);

    expect(screen.getByTestId('mcp-setup-modal')).toBeTruthy();
    expect(screen.getByTestId('mcp-config-snippet').textContent).toContain('gecko-mcp.jar');

    fireEvent.click(screen.getByTestId('mcp-tab-claude'));
    expect(screen.getByTestId('mcp-config-snippet').textContent).toContain('claude mcp add');

    fireEvent.click(screen.getByTestId('mcp-mode-python'));
    expect(screen.getByTestId('mcp-config-snippet').textContent).toContain('launch-mcp.py');

    fireEvent.click(screen.getByTestId('mcp-tab-vscode'));
    expect(screen.getByTestId('mcp-config-snippet').textContent).toContain('github.copilot.chat.mcp.servers');

    await act(async () => {
      fireEvent.click(screen.getByTestId('mcp-copy-config-btn'));
      await Promise.resolve();
    });
    expect(writeText).toHaveBeenCalledTimes(1);
    expect(screen.getByTestId('mcp-copy-config-btn').textContent).toBe('Copied!');

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onClose).toHaveBeenCalled();
  });

  it('renders Pause AI / Resume AI button in AgentPresenceBar even when locked with empty log', () => {
    const onToggleAiLock = vi.fn();
    render(
      <AgentPresenceBar
        isActive={false}
        latestEntry={null}
        entries={[]}
        aiLocked
        onToggleAiLock={onToggleAiLock}
        onDismiss={vi.fn()}
        onClearLog={vi.fn()}
      />,
    );

    const lockBtn = screen.getByTestId('agent-ai-lock-btn');
    expect(lockBtn.getAttribute('aria-pressed')).toBe('true');
    expect(lockBtn.textContent).toContain('Resume');
    fireEvent.click(lockBtn);
    expect(onToggleAiLock).toHaveBeenCalledTimes(1);
  });
});
