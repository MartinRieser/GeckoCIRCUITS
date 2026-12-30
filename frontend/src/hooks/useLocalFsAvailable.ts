import { useSyncExternalStore } from 'react';
import { getLocalFsAvailableSnapshot, subscribeLocalFsAvailability } from '../desktop';

/**
 * Reactive hook returning true when native disk access is available
 * (either inside the Tauri desktop shell or after the loopback bridge probe succeeds).
 */
export function useLocalFsAvailable(): boolean {
  return useSyncExternalStore(
    subscribeLocalFsAvailability,
    getLocalFsAvailableSnapshot,
    () => false,
  );
}
