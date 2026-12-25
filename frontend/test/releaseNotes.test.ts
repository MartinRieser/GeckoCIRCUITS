import { describe, expect, it } from 'vitest';
import {
  findReleaseEntry,
  formatVersionBadge,
  normalizeVersionKey,
  parseChangelogMarkdown,
} from '../src/tools/releaseNotes';

const SAMPLE_MD = `
# Changelog

## Unreleased

### Added
- **Draft**: ignored item

## v52-2026 (2026-12)

### Added
- **Motor Drives**: Added PMSM and \`LK_INV_AVG\` (54).
- Standalone bullet item

### Fixed
- **DRC**: Cleared warnings.

## v44-2026 (2026-10)

### Added
- **Examples**: Integrated browser.
`;

describe('releaseNotes', () => {
  it('normalizes CalVer tags and WiX/SemVer CalVer tuples', () => {
    expect(normalizeVersionKey('v52-2026')).toBe('52-2026');
    expect(normalizeVersionKey('26.52.0')).toBe('52-2026');
    expect(normalizeVersionKey('27.1.0')).toBe('1-2027');
    expect(normalizeVersionKey('v01-2027')).toBe('1-2027');
    expect(formatVersionBadge('26.52.0')).toBe('v52-2026');
  });

  it('parses Keep-a-Changelog markdown and skips Unreleased', () => {
    const entries = parseChangelogMarkdown(SAMPLE_MD);
    expect(entries).toHaveLength(2);
    expect(entries[0].version).toBe('52-2026');
    expect(entries[0].subtitle).toBe('2026-12');
    expect(entries[0].sections).toHaveLength(2);
    expect(entries[0].sections[0].items[0]).toEqual({
      title: 'Motor Drives',
      body: 'Added PMSM and `LK_INV_AVG` (54).',
    });
    expect(entries[0].sections[0].items[1]).toEqual({
      body: 'Standalone bullet item',
    });
  });

  it('finds exact version entry and falls back to latest when unknown', () => {
    const entries = parseChangelogMarkdown(SAMPLE_MD);
    expect(findReleaseEntry(entries, '26.44.0')?.version).toBe('44-2026');
    expect(findReleaseEntry(entries, '99-2030')?.version).toBe('52-2026');
    expect(findReleaseEntry([], '52-2026')).toBeNull();
  });
});
