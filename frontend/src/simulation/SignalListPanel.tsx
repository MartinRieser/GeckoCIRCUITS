/**
 * Searchable "All Signals" side rail for ScopeViewTab.
 * Displays all recorded signals with live hover/cursor values, domain filters,
 * schematic hover highlighting, click-to-toggle, and drag-to-graph support.
 */
import { useMemo, useState } from 'react';
import { formatSignificant, type ReadoutDigits } from './axisFormat';
import { inferSignalUnit } from './charts/useChartInteractions';

/** Props for the searchable {@link SignalListPanel} side rail. */
export interface SignalListPanelProps {
  /** All recorded (and active math) signal names available to plot. */
  signalNames: string[];
  /** Signal names currently plotted on the active scope/register. */
  activeChannels: string[];
  /** Simulation results mapping (including evaluated math channels). */
  results: Record<string, number[]> | null;
  /** Simulation time vector. */
  timeArray: number[];
  /** Sample index under the hover crosshair, if any. */
  hoverIndex: number | null;
  /** Sample index of Cursor A, if any. */
  cursorIndex: number | null;
  /** Resolves trace color for a signal name. */
  colorOf: (name: string) => string;
  /** Numeric readout precision setting. */
  digits?: ReadoutDigits;
  /** Toggles plotting of a signal on the active scope. */
  onToggleChannel: (signalName: string) => void;
  /** Optional hover callback for cross-probing highlight sync. */
  onHoverSignal?: (signalName: string | null) => void;
  /** Optional close button callback. */
  onClose?: () => void;
}

type DomainFilter = 'all' | 'V' | 'I' | 'Ctrl';

function classifySignalDomain(name: string): 'V' | 'I' | 'Ctrl' {
  const lower = name.toLowerCase();
  if (/^(i\(|i_|il\b|iout\b|iin\b|i_?[0-9])/.test(lower)) return 'I';
  if (/^(v\(|u_|v_|vout\b|vin\b|vbus\b|vc\b|v_?[0-9])/.test(lower)) return 'V';
  return 'Ctrl';
}

/**
 * Searchable "All Signals" side rail with domain filters (`All`/`V`/`I`/`Ctrl`),
 * live sample readouts, click-to-toggle plotting, and HTML5 drag-to-graph.
 */
export function SignalListPanel({
  signalNames,
  activeChannels,
  results,
  timeArray,
  hoverIndex,
  cursorIndex,
  colorOf,
  digits = 'auto',
  onToggleChannel,
  onHoverSignal,
  onClose,
}: SignalListPanelProps) {
  const [search, setSearch] = useState('');
  const [domain, setDomain] = useState<DomainFilter>('all');

  const activeSet = useMemo(() => new Set(activeChannels), [activeChannels]);
  const sampleIdx =
    hoverIndex !== null && hoverIndex >= 0
      ? hoverIndex
      : cursorIndex !== null && cursorIndex >= 0
        ? cursorIndex
        : Math.max(0, timeArray.length - 1);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return signalNames.filter((sig) => {
      if (domain !== 'all' && classifySignalDomain(sig) !== domain) return false;
      if (q && !sig.toLowerCase().includes(q)) return false;
      return true;
    });
  }, [signalNames, domain, search]);

  return (
    <aside className="scope-signal-rail" data-testid="scope-signal-rail">
      <div className="signal-rail-header">
        <span className="signal-rail-title">All Signals ({signalNames.length})</span>
        {onClose && (
          <button
            type="button"
            className="signal-rail-close"
            onClick={onClose}
            aria-label="Close All Signals panel"
          >
            ×
          </button>
        )}
      </div>

      <div className="signal-rail-controls">
        <input
          type="search"
          className="signal-rail-search"
          data-testid="signal-rail-search"
          placeholder="Filter signals..."
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
        <div className="signal-rail-domain-chips">
          {(['all', 'V', 'I', 'Ctrl'] as const).map((d) => (
            <button
              key={d}
              type="button"
              data-testid={`signal-domain-${d}`}
              className={`signal-domain-chip${domain === d ? ' active' : ''}`}
              onClick={() => setDomain(d)}
            >
              {d === 'all' ? 'All' : d}
            </button>
          ))}
        </div>
      </div>

      <div className="signal-rail-list">
        {filtered.length === 0 ? (
          <div className="signal-rail-empty">No matching signals</div>
        ) : (
          filtered.map((sig) => {
            const plotted = activeSet.has(sig);
            const color = colorOf(sig);
            const val = results?.[sig]?.[sampleIdx];
            const unit = inferSignalUnit(sig);
            return (
              <div
                key={sig}
                className={`signal-rail-row${plotted ? ' plotted' : ''}`}
                data-testid={`signal-rail-row-${sig}`}
                draggable
                onDragStart={(e) => {
                  e.dataTransfer.setData('text/gecko-signal', sig);
                  e.dataTransfer.setData('text/plain', sig);
                  e.dataTransfer.effectAllowed = 'copyMove';
                }}
                onMouseEnter={() => onHoverSignal?.(sig)}
                onMouseLeave={() => onHoverSignal?.(null)}
                onClick={() => onToggleChannel(sig)}
                title={`${sig} — click to ${plotted ? 'remove from' : 'plot on'} scope, or drag onto a graph`}
              >
                <span className="signal-rail-dot" style={{ background: plotted ? color : 'var(--border-light)' }} />
                <span className="signal-rail-name">{sig}</span>
                <span className="signal-rail-val tabular-nums">
                  {val !== undefined && Number.isFinite(val)
                    ? formatSignificant(val, unit, digits)
                    : '—'}
                </span>
              </div>
            );
          })
        )}
      </div>
    </aside>
  );
}
