/**
 * Auto-update and post-update "What's New" state hook.
 *
 * Inside the Tauri 2 desktop shell (`withGlobalTauri: true`), checks for signed
 * updates against GitHub Releases via `plugin:updater|check`, stops the Java
 * engine sidecar cleanly before installation (avoiding locked JARs on Windows),
 * and relaunches via `plugin:process|restart`.
 *
 * In standard browser / web mode, update checks are safely no-ops while the
 * release notes modal remains available on demand from the navbar version badge.
 */
import { useCallback, useEffect, useState } from 'react';
import { isDesktop } from '../desktop';
import { normalizeVersionKey } from './releaseNotes';

export type UpdateStatus =
  | 'idle'
  | 'checking'
  | 'up-to-date'
  | 'available'
  | 'downloading'
  | 'ready'
  | 'error';

export interface AvailableUpdateInfo {
  /** Updater resource handle returned by `plugin:updater|check`. */
  rid?: number;
  version: string;
  currentVersion: string;
  notes: string;
  date?: string;
}

const STORAGE_KEYS = {
  lastSeenVersion: 'gecko-last-seen-version',
  autoCheck: 'gecko-auto-check-updates',
  showWhatsNew: 'gecko-show-whats-new',
  skippedVersion: 'gecko-skipped-update-version',
} as const;

function readBoolPref(key: string, defaultValue: boolean): boolean {
  try {
    const raw = localStorage.getItem(key);
    if (raw === null) return defaultValue;
    return raw === 'true';
  } catch {
    return defaultValue;
  }
}

function writePref(key: string, value: string): void {
  try {
    localStorage.setItem(key, value);
  } catch (err) {
    console.debug('Failed to persist updater preference:', err);
  }
}

function readPref(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function getTauriInvoke():
  | ((command: string, args?: Record<string, unknown>) => Promise<unknown>)
  | undefined {
  return (
    globalThis as {
      __TAURI__?: {
        core?: {
          invoke?: (command: string, args?: Record<string, unknown>) => Promise<unknown>;
        };
      };
    }
  ).__TAURI__?.core?.invoke;
}

export interface UseAutoUpdaterOptions {
  /** Current running application version from `/gecko/api/health`. */
  currentVersion: string | null;
}

export interface AutoUpdaterState {
  status: UpdateStatus;
  availableUpdate: AvailableUpdateInfo | null;
  errorMessage: string | null;
  isDesktopApp: boolean;
  autoCheckEnabled: boolean;
  showWhatsNewEnabled: boolean;
  whatsNewPending: boolean;
  setAutoCheckEnabled: (enabled: boolean) => void;
  setShowWhatsNewEnabled: (enabled: boolean) => void;
  dismissWhatsNew: () => void;
  skipAvailableUpdate: () => void;
  checkForUpdates: (opts?: { manual?: boolean }) => Promise<void>;
  installUpdate: () => Promise<void>;
}

/**
 * Manages background update checks, user update preferences, and first-launch
 * "What's New" detection after upgrading to a new version.
 */
export function useAutoUpdater({ currentVersion }: UseAutoUpdaterOptions): AutoUpdaterState {
  const isDesktopApp = isDesktop();
  const [status, setStatus] = useState<UpdateStatus>('idle');
  const [availableUpdate, setAvailableUpdate] = useState<AvailableUpdateInfo | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [autoCheckEnabled, setAutoCheckState] = useState(() =>
    readBoolPref(STORAGE_KEYS.autoCheck, true),
  );
  const [showWhatsNewEnabled, setShowWhatsNewState] = useState(() =>
    readBoolPref(STORAGE_KEYS.showWhatsNew, true),
  );
  const [whatsNewPending, setWhatsNewPending] = useState(false);

  const setAutoCheckEnabled = useCallback((enabled: boolean) => {
    setAutoCheckState(enabled);
    writePref(STORAGE_KEYS.autoCheck, String(enabled));
  }, []);

  const setShowWhatsNewEnabled = useCallback((enabled: boolean) => {
    setShowWhatsNewState(enabled);
    writePref(STORAGE_KEYS.showWhatsNew, String(enabled));
  }, []);

  const dismissWhatsNew = useCallback(() => {
    setWhatsNewPending(false);
    if (currentVersion) {
      writePref(STORAGE_KEYS.lastSeenVersion, normalizeVersionKey(currentVersion));
    }
  }, [currentVersion]);

  // Detect version upgrade on startup (VS Code-style "What's New")
  useEffect(() => {
    if (!currentVersion) return;
    const normalized = normalizeVersionKey(currentVersion);
    if (!normalized) return;
    const lastSeen = readPref(STORAGE_KEYS.lastSeenVersion);
    if (lastSeen === null) {
      // First run: record current version without popping up a modal immediately
      writePref(STORAGE_KEYS.lastSeenVersion, normalized);
      return;
    }
    if (lastSeen !== normalized && showWhatsNewEnabled) {
      setWhatsNewPending(true);
    }
  }, [currentVersion, showWhatsNewEnabled]);

  const checkForUpdates = useCallback(
    async ({ manual = false }: { manual?: boolean } = {}) => {
      const invoke = getTauriInvoke();
      if (!invoke) {
        if (manual) {
          setStatus('up-to-date');
          setErrorMessage('In-app auto-updates are available in the GeckoCIRCUITS desktop app.');
        }
        return;
      }

      setStatus('checking');
      setErrorMessage(null);
      try {
        const result = (await invoke('plugin:updater|check', {
          headers: undefined,
          timeout: 15000,
        })) as
          | {
              rid?: number;
              available?: boolean;
              version?: string;
              currentVersion?: string;
              body?: string;
              date?: string;
            }
          | null
          | undefined;

        if (result && result.version && result.available !== false) {
          const skipped = readPref(STORAGE_KEYS.skippedVersion);
          if (!manual && skipped === normalizeVersionKey(result.version)) {
            setStatus('idle');
            return;
          }
          setAvailableUpdate({
            rid: result.rid,
            version: result.version,
            currentVersion: result.currentVersion ?? currentVersion ?? '',
            notes: result.body ?? '',
            date: result.date,
          });
          setStatus('available');
        } else {
          setAvailableUpdate(null);
          setStatus(manual ? 'up-to-date' : 'idle');
        }
      } catch (err) {
        if (manual) {
          setStatus('error');
          setErrorMessage(
            err instanceof Error
              ? err.message
              : 'Could not check for updates. Verify your internet connection and signing config.',
          );
        } else {
          setStatus('idle');
        }
      }
    },
    [currentVersion],
  );

  // Silent delayed startup check in desktop mode
  useEffect(() => {
    if (!isDesktopApp || !autoCheckEnabled) return;
    const timer = window.setTimeout(() => {
      void checkForUpdates({ manual: false });
    }, 3500);
    return () => window.clearTimeout(timer);
  }, [isDesktopApp, autoCheckEnabled, checkForUpdates]);

  const skipAvailableUpdate = useCallback(() => {
    if (availableUpdate?.version) {
      writePref(STORAGE_KEYS.skippedVersion, normalizeVersionKey(availableUpdate.version));
    }
    setAvailableUpdate(null);
    setStatus('idle');
  }, [availableUpdate]);

  const installUpdate = useCallback(async () => {
    const invoke = getTauriInvoke();
    if (!invoke || availableUpdate?.rid === undefined) return;
    setStatus('downloading');
    setErrorMessage(null);
    try {
      // Stop the Java sidecar first so Windows installers never hit locked JARs
      await invoke('stop_engine_for_update');
      await invoke('plugin:updater|download_and_install', {
        rid: availableUpdate.rid,
      });
      setStatus('ready');
      await invoke('plugin:process|restart');
    } catch (err) {
      setStatus('error');
      setErrorMessage(err instanceof Error ? err.message : 'Update installation failed.');
    }
  }, [availableUpdate]);

  return {
    status,
    availableUpdate,
    errorMessage,
    isDesktopApp,
    autoCheckEnabled,
    showWhatsNewEnabled,
    whatsNewPending,
    setAutoCheckEnabled,
    setShowWhatsNewEnabled,
    dismissWhatsNew,
    skipAvailableUpdate,
    checkForUpdates,
    installUpdate,
  };
}
