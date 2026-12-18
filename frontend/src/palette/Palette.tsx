/**
 * Component palette with visual SVG schematic symbols, categorized tabs,
 * instant search filtering, keyboard shortcut hints, collapsible category
 * groups, recent parts strip, and drag-and-drop / click-to-arm support.
 */
import { useMemo, useState } from 'react';
import type { CatalogEntry } from '../model/types';
import { CATEGORIES, getComponentMeta } from '../model/componentSchema';
import type { CategoryId } from '../model/componentSchema';
import { ControlComponentType } from '../model/constants';
import { SymbolPreview } from '../canvas/symbols';

/**
 * Props for the {@link Palette} component sidebar.
 */
export interface PaletteProps {
  /** List of available catalog entries from engine or standard component library. */
  catalog: CatalogEntry[];
  /** Callback invoked when the user selects or drags a component to place it on the canvas. */
  onArm: (entry: CatalogEntry) => void;
  /** Optional callback invoked when the user clicks the collapse button. */
  onCollapse?: () => void;
}

const RECENT_PARTS_KEY = 'gecko-recent-parts';

const GROUP_SHORT_LABELS: Record<string, string> = {
  documentation: 'Documentation',
  passives: 'Passives',
  sources: 'Sources',
  semiconductors: 'Semiconductors',
  switches: 'Switches',
  transformers: 'Transformers & Coupled',
  machines: 'Motors & Op-Amps',
  sensors: 'Sensors & Probes',
  terminals: 'Terminals',
  control: 'Control & Signal',
  logic: 'Logic Gates',
  thermal: 'Thermal Domain',
};

/**
 * Searchable, categorized component palette with collapsible category sections,
 * recent parts strip, and drag/click arming.
 */
export function Palette({ catalog, onArm, onCollapse }: PaletteProps) {
  const [filter, setFilter] = useState('');
  const [selectedCategory, setSelectedCategory] = useState<CategoryId>('all');
  const [collapsedGroups, setCollapsedGroups] = useState<Record<string, boolean>>({});
  const [recentKeys, setRecentKeys] = useState<string[]>(() => {
    try {
      const raw = localStorage.getItem(RECENT_PARTS_KEY);
      const parsed = raw ? (JSON.parse(raw) as unknown) : [];
      return Array.isArray(parsed) ? parsed.filter((x): x is string => typeof x === 'string') : [];
    } catch {
      return [];
    }
  });

  const handleArmEntry = (entry: CatalogEntry) => {
    const key = `${entry.family}-${entry.type}`;
    setRecentKeys((prev) => {
      const next = [key, ...prev.filter((k) => k !== key)].slice(0, 5);
      try {
        localStorage.setItem(RECENT_PARTS_KEY, JSON.stringify(next));
      } catch {
        /* storage unavailable */
      }
      return next;
    });
    onArm(entry);
  };

  // Augment catalog entries with schema metadata (hide legacy Java block and Scope from new part palette)
  const catalogWithMeta = useMemo(() => {
    return (catalog || [])
      .filter(
        (entry) =>
          entry.type !== ControlComponentType.LEGACY_JAVA_FUNCTION &&
          entry.name !== 'C_JAVA_FUNCTION' &&
          entry.type !== ControlComponentType.SCOPE &&
          entry.type !== ControlComponentType.LEGACY_SCOPE &&
          entry.name !== 'CONTROL_SCOPE' &&
          entry.name !== 'SCOPE',
      )
      .map((entry) => {
        const meta = getComponentMeta(entry.type, entry.family, entry.name);
        return {
          ...entry,
          meta,
          displayName: meta.displayName,
          category: meta.category,
          shortcut: meta.shortcut,
          description: meta.description,
        };
      })
      .filter((entry) => !entry.meta.disabled);
  }, [catalog]);

  // Category item counts
  const categoryCounts = useMemo(() => {
    const counts: Record<string, number> = { all: catalogWithMeta.length };
    for (const entry of catalogWithMeta) {
      counts[entry.category] = (counts[entry.category] || 0) + 1;
    }
    return counts;
  }, [catalogWithMeta]);

  // Filter and group
  const filteredEntries = useMemo(() => {
    const needle = filter.trim().toLowerCase();
    return catalogWithMeta.filter((entry) => {
      const matchesCategory =
        selectedCategory === 'all' || entry.category === selectedCategory;
      if (!matchesCategory) return false;

      if (!needle) return true;
      return (
        entry.displayName.toLowerCase().includes(needle) ||
        entry.name.toLowerCase().includes(needle) ||
        entry.description.toLowerCase().includes(needle) ||
        (entry.shortcut && entry.shortcut.toLowerCase() === needle)
      );
    });
  }, [catalogWithMeta, filter, selectedCategory]);

  const groupedSections = useMemo(() => {
    if (selectedCategory !== 'all' || filter.trim() !== '') return null;
    const byCat = new Map<string, typeof filteredEntries>();
    for (const entry of filteredEntries) {
      const list = byCat.get(entry.category) ?? [];
      list.push(entry);
      byCat.set(entry.category, list);
    }
    return CATEGORIES.filter((c) => c.id !== 'all' && byCat.has(c.id)).map((c) => ({
      id: c.id,
      label: GROUP_SHORT_LABELS[c.id] || c.label,
      entries: byCat.get(c.id)!,
    }));
  }, [selectedCategory, filter, filteredEntries]);

  const recentEntries = useMemo(() => {
    if (recentKeys.length === 0) return [];
    return recentKeys
      .map((k) => catalogWithMeta.find((e) => `${e.family}-${e.type}` === k))
      .filter((e): e is (typeof catalogWithMeta)[number] => Boolean(e));
  }, [recentKeys, catalogWithMeta]);

  const renderCard = (entry: (typeof filteredEntries)[number]) => (
    <button
      key={`${entry.family}-${entry.type}`}
      type="button"
      className="component-card palette-entry"
      onClick={() => handleArmEntry(entry)}
      draggable
      onDragStart={(e) => {
        e.dataTransfer.setData('text/plain', JSON.stringify(entry));
        handleArmEntry(entry);
      }}
      title={`${entry.displayName} — click to arm, then click the sheet; or drag onto the sheet`}
    >
      <div className="card-symbol-wrap">
        <SymbolPreview
          type={entry.type}
          family={entry.family}
          size={44}
          color={entry.family === 'CONTROL' ? '#4ade80' : entry.family === 'THERM' ? '#fb923c' : undefined}
        />
      </div>
      <div className="card-info">
        <div className="card-name-row">
          <span className="card-name">{entry.displayName}</span>
          {entry.shortcut && <kbd className="card-shortcut">{entry.shortcut}</kbd>}
        </div>
        <span className="card-desc">{entry.description}</span>
      </div>
    </button>
  );

  return (
    <div className="palette-container">
      <div className="palette-header">
        <div className="palette-title-row">
          <span className="palette-title">Components</span>
          {onCollapse && (
            <button
              type="button"
              className="sidebar-toggle-btn"
              onClick={onCollapse}
              title="Collapse palette panel (Ctrl+B)"
              style={{ height: '22px', padding: '0 6px', fontSize: '10px' }}
            >
              ◀
            </button>
          )}
        </div>

        <div className="palette-search-box">
          <input
            type="search"
            className="palette-search-input"
            placeholder="Search parts (e.g. Resistor, R, 24V)..."
            value={filter}
            onChange={(e) => setFilter(e.target.value)}
          />
          {filter && (
            <button
              type="button"
              className="palette-search-clear"
              onClick={() => setFilter('')}
              title="Clear search"
            >
              ✕
            </button>
          )}
        </div>

        <div className="palette-category-row">
          <div className="palette-category-select-wrapper">
            <select
              id="palette-category-select"
              className="palette-category-select"
              value={selectedCategory}
              onChange={(e) => setSelectedCategory(e.target.value as CategoryId)}
              aria-label="Filter components by category"
            >
              {CATEGORIES.map((cat) => {
                const count = categoryCounts[cat.id] ?? 0;
                if (cat.id !== 'all' && count === 0) return null;
                return (
                  <option key={cat.id} value={cat.id}>
                    {cat.label}
                  </option>
                );
              })}
            </select>
            <span className="palette-category-caret">▾</span>
          </div>
          {selectedCategory !== 'all' && (
            <button
              type="button"
              className="palette-category-reset-btn"
              onClick={() => setSelectedCategory('all')}
              title="Reset to All Components"
            >
              All
            </button>
          )}
        </div>
      </div>

      <div className="palette-body">
        {filteredEntries.length === 0 ? (
          <div className="palette-empty">
            <span>No components found</span>
            {filter && (
              <button
                type="button"
                className="btn-link"
                onClick={() => {
                  setFilter('');
                  setSelectedCategory('all');
                }}
              >
                Reset filters
              </button>
            )}
          </div>
        ) : groupedSections ? (
          <div className="palette-grouped-body">
            {recentEntries.length > 0 && (
              <div className="palette-recent-strip" data-testid="palette-recent-strip">
                <span className="palette-recent-label">Recent:</span>
                {recentEntries.map((entry) => (
                  <button
                    key={`recent-${entry.family}-${entry.type}`}
                    type="button"
                    className="palette-recent-pill"
                    onClick={() => handleArmEntry(entry)}
                    title={`Arm ${entry.displayName}`}
                  >
                    {entry.displayName}
                  </button>
                ))}
              </div>
            )}
            {groupedSections.map((grp) => {
              const isCollapsed = Boolean(collapsedGroups[grp.id]);
              return (
                <div
                  key={grp.id}
                  className="palette-group-box"
                  data-testid={`palette-group-${grp.id}`}
                >
                  <button
                    type="button"
                    className="palette-group-header"
                    aria-expanded={!isCollapsed}
                    onClick={() =>
                      setCollapsedGroups((prev) => ({ ...prev, [grp.id]: !prev[grp.id] }))
                    }
                  >
                    <span>{isCollapsed ? '▸' : '▾'} {grp.label}</span>
                    <span className="palette-group-count">{grp.entries.length}</span>
                  </button>
                  {!isCollapsed && (
                    <div className="palette-list">{grp.entries.map(renderCard)}</div>
                  )}
                </div>
              );
            })}
          </div>
        ) : (
          <div className="palette-list">{filteredEntries.map(renderCard)}</div>
        )}
      </div>
    </div>
  );
}
