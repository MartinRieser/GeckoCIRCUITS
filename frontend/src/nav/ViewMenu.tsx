/**
 * View Menu dropdown for theme ground selection, UI chrome scaling,
 * canvas overlays (Minimap, Readout Overlay, Energy View, Split View),
 * and launching Power Electronics Design Calculators.
 */
import { useEffect, useRef, useState } from 'react';
import { IconCheck, IconChevronDown } from '../icons';
import { THEME_OPTIONS, UI_ZOOM_STEPS, type ThemeId, type UiZoomLevel } from '../model/theme';

/** Props for the {@link ViewMenu} navigation dropdown. */
export interface ViewMenuProps {
  /** Active color theme identifier. */
  theme: ThemeId;
  /** Selects a workspace color theme. */
  onSelectTheme: (theme: ThemeId) => void;
  /** Current UI chrome zoom percentage. */
  uiZoom: UiZoomLevel;
  /** Updates the UI chrome zoom percentage. */
  onChangeUiZoom: (zoom: UiZoomLevel) => void;
  /** Whether Schematic + Scope split view is enabled. */
  splitView: boolean;
  /** Toggles Schematic + Scope split view. */
  onToggleSplitView: () => void;
  /** Whether the schematic minimap overlay is visible. */
  showMinimap: boolean;
  /** Toggles the schematic minimap overlay. */
  onToggleMinimap: () => void;
  /** Whether post-simulation schematic readouts are visible. */
  showReadoutOverlay: boolean;
  /** Toggles the post-simulation readout overlay. */
  onToggleReadoutOverlay: () => void;
  /** Whether the Energy & Power-Flow overlay is visible. */
  showEnergyView: boolean;
  /** Toggles the Energy & Power-Flow overlay. */
  onToggleEnergyView: () => void;
  /** Opens the Power Electronics Design Calculators modal. */
  onOpenCalculators: () => void;
  /** Opens the Connect AI (MCP) setup modal. */
  onOpenMcpSetup?: () => void;
}

/** Top-bar View dropdown menu with full ARIA menu semantics and Escape focus return. */
export function ViewMenu({
  theme,
  onSelectTheme,
  uiZoom,
  onChangeUiZoom,
  splitView,
  onToggleSplitView,
  showMinimap,
  onToggleMinimap,
  showReadoutOverlay,
  onToggleReadoutOverlay,
  showEnergyView,
  onToggleEnergyView,
  onOpenCalculators,
  onOpenMcpSetup,
}: ViewMenuProps) {
  const [isOpen, setIsOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement>(null);
  const triggerBtnRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!isOpen) return;
    const onDown = (e: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        setIsOpen(false);
      }
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        e.stopPropagation();
        setIsOpen(false);
        triggerBtnRef.current?.focus();
      }
    };
    window.addEventListener('mousedown', onDown);
    window.addEventListener('keydown', onKey, true);
    return () => {
      window.removeEventListener('mousedown', onDown);
      window.removeEventListener('keydown', onKey, true);
    };
  }, [isOpen]);

  const zoomIndex = UI_ZOOM_STEPS.indexOf(uiZoom);

  return (
    <div className="view-menu-wrap" ref={menuRef}>
      <button
        ref={triggerBtnRef}
        type="button"
        className={`file-menu-btn${isOpen ? ' active' : ''}`}
        data-testid="view-menu-btn"
        aria-haspopup="true"
        aria-expanded={isOpen}
        onClick={() => setIsOpen((p) => !p)}
      >
        <span>View</span>
        <IconChevronDown size={11} />
      </button>
      {isOpen && (
        <div
          className="file-menu-dropdown view-menu-dropdown"
          data-testid="view-menu-dropdown"
          role="menu"
          aria-label="View options"
        >
          <div className="view-menu-section-title">Theme (Ctrl+Shift+L)</div>
          <div className="view-menu-theme-row" role="group" aria-label="Color theme">
            {THEME_OPTIONS.map((t) => (
              <button
                key={t.id}
                type="button"
                data-testid={`view-theme-${t.id}`}
                aria-pressed={theme === t.id}
                className={`view-theme-chip${theme === t.id ? ' active' : ''}`}
                onClick={() => onSelectTheme(t.id)}
              >
                {t.label}
              </button>
            ))}
          </div>
          <div className="file-menu-divider" />
          <div className="view-menu-section-title">Interface Size</div>
          <div className="view-menu-zoom-row" role="group" aria-label="Interface size">
            <button
              type="button"
              className="view-zoom-btn"
              data-testid="view-zoom-dec"
              aria-label="Decrease interface size"
              disabled={zoomIndex <= 0}
              onClick={() => {
                if (zoomIndex > 0) onChangeUiZoom(UI_ZOOM_STEPS[zoomIndex - 1]);
              }}
            >
              −
            </button>
            <span className="view-zoom-readout" data-testid="view-zoom-readout">
              {uiZoom}%
            </span>
            <button
              type="button"
              className="view-zoom-btn"
              data-testid="view-zoom-inc"
              aria-label="Increase interface size"
              disabled={zoomIndex < 0 || zoomIndex >= UI_ZOOM_STEPS.length - 1}
              onClick={() => {
                if (zoomIndex >= 0 && zoomIndex < UI_ZOOM_STEPS.length - 1) {
                  onChangeUiZoom(UI_ZOOM_STEPS[zoomIndex + 1]);
                }
              }}
            >
              +
            </button>
            <button
              type="button"
              className="view-zoom-btn"
              onClick={() => onChangeUiZoom(100)}
            >
              Reset
            </button>
          </div>
          <div className="file-menu-divider" />
          <button
            type="button"
            role="menuitemcheckbox"
            aria-checked={splitView}
            className="file-menu-item"
            onClick={() => {
              onToggleSplitView();
              setIsOpen(false);
            }}
          >
            <span className="file-menu-icon">{splitView ? <IconCheck size={12} /> : null}</span>
            <span className="file-menu-label">Split View</span>
            <span className="file-menu-shortcut">Alt+S</span>
          </button>
          <button
            type="button"
            role="menuitemcheckbox"
            aria-checked={showMinimap}
            className="file-menu-item"
            data-testid="view-toggle-minimap"
            onClick={() => {
              onToggleMinimap();
              setIsOpen(false);
            }}
          >
            <span className="file-menu-icon">{showMinimap ? <IconCheck size={12} /> : null}</span>
            <span className="file-menu-label">Canvas Minimap</span>
          </button>
          <button
            type="button"
            role="menuitemcheckbox"
            aria-checked={showReadoutOverlay}
            className="file-menu-item"
            onClick={() => {
              onToggleReadoutOverlay();
              setIsOpen(false);
            }}
          >
            <span className="file-menu-icon">{showReadoutOverlay ? <IconCheck size={12} /> : null}</span>
            <span className="file-menu-label">Readout Overlay</span>
            <span className="file-menu-shortcut">Alt+V</span>
          </button>
          <button
            type="button"
            role="menuitemcheckbox"
            aria-checked={showEnergyView}
            className="file-menu-item"
            onClick={() => {
              onToggleEnergyView();
              setIsOpen(false);
            }}
          >
            <span className="file-menu-icon">{showEnergyView ? <IconCheck size={12} /> : null}</span>
            <span className="file-menu-label">Energy View</span>
            <span className="file-menu-shortcut">Alt+E</span>
          </button>
          <div className="file-menu-divider" />
          <button
            type="button"
            role="menuitem"
            className="file-menu-item"
            data-testid="view-open-calculators"
            onClick={() => {
              onOpenCalculators();
              setIsOpen(false);
            }}
          >
            <span className="file-menu-icon" />
            <span className="file-menu-label">Design Calculators...</span>
            <span className="file-menu-shortcut">Ctrl+Shift+C</span>
          </button>
          {onOpenMcpSetup && (
            <button
              type="button"
              role="menuitem"
              className="file-menu-item"
              data-testid="view-open-mcp-setup"
              onClick={() => {
                onOpenMcpSetup();
                setIsOpen(false);
              }}
            >
              <span className="file-menu-icon" />
              <span className="file-menu-label">Connect AI (MCP)...</span>
            </button>
          )}
        </div>
      )}
    </div>
  );
}
