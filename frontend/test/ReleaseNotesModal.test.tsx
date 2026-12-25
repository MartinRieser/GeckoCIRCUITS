import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { ReleaseNotesModal } from '../src/modals/ReleaseNotesModal';
import type { AutoUpdaterState } from '../src/tools/useAutoUpdater';

function makeUpdater(overrides: Partial<AutoUpdaterState> = {}): AutoUpdaterState {
  return {
    status: 'idle',
    availableUpdate: null,
    errorMessage: null,
    isDesktopApp: true,
    autoCheckEnabled: true,
    showWhatsNewEnabled: true,
    whatsNewPending: false,
    setAutoCheckEnabled: vi.fn(),
    setShowWhatsNewEnabled: vi.fn(),
    dismissWhatsNew: vi.fn(),
    skipAvailableUpdate: vi.fn(),
    checkForUpdates: vi.fn(async () => {}),
    installUpdate: vi.fn(async () => {}),
    ...overrides,
  };
}

describe('ReleaseNotesModal', () => {
  it('renders bundled What\'s New notes for the current version', () => {
    render(
      <ReleaseNotesModal
        isOpen
        currentVersion="52-2026"
        updater={makeUpdater()}
        onClose={vi.fn()}
      />,
    );
    expect(screen.getByTestId('release-notes-modal')).toBeTruthy();
    expect(screen.getByText(/Release Notes — v52-2026/)).toBeTruthy();
    expect(screen.getByText(/Electric Machines, Motor Drives & SIL Suite/)).toBeTruthy();
  });

  it('shows available update details and invokes install / skip actions', () => {
    const installUpdate = vi.fn(async () => {});
    const skipAvailableUpdate = vi.fn();
    render(
      <ReleaseNotesModal
        isOpen
        currentVersion="52-2026"
        initialTab="updates"
        updater={makeUpdater({
          status: 'available',
          availableUpdate: {
            rid: 1,
            version: '27.1.0',
            currentVersion: '26.52.0',
            notes: '### Fixed\n- New year rollover works!',
          },
          installUpdate,
          skipAvailableUpdate,
        })}
        onClose={vi.fn()}
      />,
    );

    expect(screen.getByTestId('update-available-box')).toBeTruthy();
    expect(screen.getByText('v1-2027')).toBeTruthy();
    fireEvent.click(screen.getByTestId('install-update-btn'));
    expect(installUpdate).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByTestId('skip-update-btn'));
    expect(skipAvailableUpdate).toHaveBeenCalledTimes(1);
  });

  it('triggers manual update check and switches to Updates tab', () => {
    const checkForUpdates = vi.fn(async () => {});
    render(
      <ReleaseNotesModal
        isOpen
        currentVersion="52-2026"
        updater={makeUpdater({ checkForUpdates })}
        onClose={vi.fn()}
      />,
    );
    fireEvent.click(screen.getByTestId('check-updates-btn'));
    expect(checkForUpdates).toHaveBeenCalledWith({ manual: true });
    expect(screen.getByTestId('update-status-message')).toBeTruthy();
  });
});
