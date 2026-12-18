/**
 * Multi-theme definitions (5 contrast-calibrated grounds inspired by BetterSPICE)
 * and UI scaling helpers.
 */

/** Supported workspace color theme identifiers. */
export type ThemeId = 'dark' | 'graphite' | 'slate' | 'gray' | 'light';

/** Metadata for each available theme ground in the View menu selector. */
export const THEME_OPTIONS: { id: ThemeId; label: string; ground: 'dark' | 'light' }[] = [
  { id: 'dark', label: 'Dark', ground: 'dark' },
  { id: 'graphite', label: 'Graphite', ground: 'dark' },
  { id: 'slate', label: 'Slate', ground: 'dark' },
  { id: 'gray', label: 'Gray', ground: 'light' },
  { id: 'light', label: 'Light', ground: 'light' },
];

/** Discrete UI chrome zoom percentages exposed in the View menu. */
export const UI_ZOOM_STEPS = [90, 100, 110, 120, 130, 140, 150] as const;

/** Allowed UI chrome zoom step values (%). */
export type UiZoomLevel = (typeof UI_ZOOM_STEPS)[number];

/** Returns true when the given theme uses a light background ground. */
export function isLightTheme(theme: ThemeId | string): boolean {
  return theme === 'light' || theme === 'gray';
}

/** Validates and normalizes a persisted theme string, defaulting to `'dark'`. */
export function normalizeTheme(raw: string | null | undefined): ThemeId {
  if (raw === 'dark' || raw === 'graphite' || raw === 'slate' || raw === 'gray' || raw === 'light') {
    return raw;
  }
  return 'dark';
}

/** Returns the next theme in the `THEME_OPTIONS` cycle. */
export function nextTheme(current: ThemeId): ThemeId {
  const idx = THEME_OPTIONS.findIndex((t) => t.id === current);
  const nextIdx = (idx + 1) % THEME_OPTIONS.length;
  return THEME_OPTIONS[nextIdx].id;
}

/** Snaps an arbitrary numeric zoom percentage to the nearest `UI_ZOOM_STEPS` entry. */
export function clampUiZoom(raw: number): UiZoomLevel {
  let best: UiZoomLevel = 100;
  let bestDiff = Infinity;
  for (const step of UI_ZOOM_STEPS) {
    const diff = Math.abs(step - raw);
    if (diff < bestDiff) {
      bestDiff = diff;
      best = step;
    }
  }
  return best;
}
