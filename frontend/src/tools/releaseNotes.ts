/**
 * Pure release-notes parser and version formatting helpers.
 *
 * The bundled `docs/resources/changelog.md` text is injected at build time
 * via Vite's `__GECKO_CHANGELOG_MD__` define so the "What's New" dialog
 * always works offline inside the desktop shell.
 */

export interface ReleaseNoteItem {
  /** Optional bold lead-in label (e.g. "Electric Machines"). */
  title?: string;
  /** Remaining body text of the bullet point. */
  body: string;
}

export interface ReleaseNoteSection {
  /** Section heading such as "Added", "Changed", or "Fixed". */
  heading: string;
  items: ReleaseNoteItem[];
}

export interface ReleaseNoteEntry {
  /** Normalized version label without leading `v` (e.g. "52-2026" or "1.1.0"). */
  version: string;
  /** Original heading text (e.g. "v52-2026 (2026-12)"). */
  heading: string;
  /** Optional release date / subtitle extracted from parentheses. */
  subtitle?: string;
  sections: ReleaseNoteSection[];
}

declare const __GECKO_CHANGELOG_MD__: string | undefined;

/** Returns the build-time embedded changelog markdown string. */
export function getBundledChangelogMarkdown(): string {
  try {
    return typeof __GECKO_CHANGELOG_MD__ === 'string' ? __GECKO_CHANGELOG_MD__ : '';
  } catch {
    return '';
  }
}

/**
 * Normalizes a release/tag version string for matching:
 * - `"v52-2026"` -> `"52-2026"`
 * - `"26.52.0"`  -> `"52-2026"` (WiX/SemVer CalVer form emitted by set-version.py)
 * - `"v1.1.0"`   -> `"1.1.0"`
 */
export function normalizeVersionKey(raw: string | null | undefined): string {
  if (!raw) return '';
  const cleaned = raw.trim().replace(/^v/i, '');
  const calverSemver = /^(\d{1,3})\.(\d{1,2})\.0$/.exec(cleaned);
  if (calverSemver) {
    const yy = Number(calverSemver[1]);
    const week = Number(calverSemver[2]);
    if (yy >= 20 && yy <= 99 && week >= 1 && week <= 53) {
      return `${week}-${2000 + yy}`;
    }
  }
  const calverTag = /^0*(\d{1,2})-(\d{4})$/.exec(cleaned);
  if (calverTag) {
    return `${Number(calverTag[1])}-${calverTag[2]}`;
  }
  return cleaned;
}

/** Human-friendly badge label (always prefixed with `v`). */
export function formatVersionBadge(raw: string | null | undefined): string {
  const key = normalizeVersionKey(raw);
  return key ? `v${key}` : '';
}

/**
 * Parses a Keep-a-Changelog style markdown document (like `docs/resources/changelog.md`)
 * into structured release entries.
 */
export function parseChangelogMarkdown(markdown: string): ReleaseNoteEntry[] {
  if (!markdown.trim()) return [];
  const entries: ReleaseNoteEntry[] = [];
  let current: ReleaseNoteEntry | null = null;
  let section: ReleaseNoteSection | null = null;

  for (const rawLine of markdown.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (line.startsWith('## ')) {
      const heading = line.slice(3).trim();
      if (/^unreleased$/i.test(heading)) {
        current = null;
        section = null;
        continue;
      }
      const m = /^(v?[^\s(]+)(?:\s*\(([^)]+)\))?/.exec(heading);
      const version = normalizeVersionKey(m?.[1] ?? heading);
      current = {
        version,
        heading,
        subtitle: m?.[2]?.trim(),
        sections: [],
      };
      entries.push(current);
      section = null;
      continue;
    }

    if (!current) continue;

    if (line.startsWith('### ')) {
      section = { heading: line.slice(4).trim(), items: [] };
      current.sections.push(section);
      continue;
    }

    if (line.startsWith('- ')) {
      if (!section) {
        section = { heading: 'Highlights', items: [] };
        current.sections.push(section);
      }
      const itemText = line.slice(2).trim();
      const boldMatch = /^\*\*([^*]+)\*\*\s*[:–—-]?\s*(.*)$/.exec(itemText);
      if (boldMatch) {
        section.items.push({
          title: boldMatch[1].trim(),
          body: boldMatch[2].trim(),
        });
      } else {
        section.items.push({ body: itemText });
      }
    }
  }

  return entries;
}

/**
 * Finds the changelog entry matching `version`, falling back to the latest entry
 * if no exact match exists.
 */
export function findReleaseEntry(
  entries: ReleaseNoteEntry[],
  version: string | null | undefined,
): ReleaseNoteEntry | null {
  if (entries.length === 0) return null;
  const key = normalizeVersionKey(version);
  if (key) {
    const exact = entries.find((e) => e.version === key);
    if (exact) return exact;
  }
  return entries[0];
}
