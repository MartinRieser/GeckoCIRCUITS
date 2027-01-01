/**
 * Floating right-click DSO context menu extracted from ScopeViewTab.
 */
import type { Dispatch, RefObject, SetStateAction } from 'react';
import { formatEngineeringValue } from '../../model/componentSchema';
import type { ScopeDisplayLayout } from '../../model/constants';
import type { GraphRegister } from '../../model/types';
import {
  IconAutoGroup,
  IconCursors,
  IconExport,
  IconFft,
  IconFit,
  IconGrid2,
  IconLosses,
  IconMetrics,
  IconPlus,
} from '../../icons';

export interface ScopeContextMenuProps {
  menuRef: RefObject<HTMLDivElement | null>;
  x: number;
  y: number;
  sampleIdx: number | null;
  timeArray: number[];
  graphRegister?: GraphRegister | null;
  selectedScope: string;
  effectiveDisplayLayout: ScopeDisplayLayout;
  yScaleMode: 'auto' | 'fixed';
  drawerTab: 'fft' | 'losses' | 'metrics' | null;
  layoutSubmenuOpen: boolean;
  onLayoutSubmenuOpenChange: (open: boolean | ((prev: boolean) => boolean)) => void;
  onPlaceCursor: (type: 'A' | 'B', sampleIdx: number) => void;
  onSetActiveCursor: (c: 'A' | 'B') => void;
  onClearCursors: () => void;
  onResetZoom: () => void;
  onToggleYScaleMode: () => void;
  onAutoGroupSignals: () => void;
  onSetScopeLayout: (layout: ScopeDisplayLayout) => void;
  onDisplayLayoutChange?: (layout: ScopeDisplayLayout) => void;
  onOpenChannelManager: () => void;
  onSetDrawerTab: Dispatch<SetStateAction<'fft' | 'losses' | 'metrics' | null>>;
  onExportCsv: () => void;
  onExportPng: () => void;
  onClose: () => void;
}

/** DSO context menu rendered on waveform right-click. */
export function ScopeContextMenu({
  menuRef,
  x,
  y,
  sampleIdx,
  timeArray,
  graphRegister,
  selectedScope,
  effectiveDisplayLayout,
  yScaleMode,
  drawerTab,
  layoutSubmenuOpen,
  onLayoutSubmenuOpenChange,
  onPlaceCursor,
  onSetActiveCursor,
  onClearCursors,
  onResetZoom,
  onToggleYScaleMode,
  onAutoGroupSignals,
  onSetScopeLayout,
  onDisplayLayoutChange,
  onOpenChannelManager,
  onSetDrawerTab,
  onExportCsv,
  onExportPng,
  onClose,
}: ScopeContextMenuProps) {
  return (
    <div
      ref={menuRef}
      className="context-menu scope-context-menu"
      data-testid="scope-context-menu"
      style={{
        left:
          typeof window !== 'undefined' && window.innerWidth > 260
            ? Math.min(x, window.innerWidth - 245)
            : x,
        top:
          typeof window !== 'undefined' && window.innerHeight > 440
            ? Math.min(y, window.innerHeight - 390)
            : y,
      }}
      onContextMenu={(e) => e.preventDefault()}
    >
      <div className="context-menu-header">
        <span>Oscilloscope</span>
        {sampleIdx !== null && timeArray[sampleIdx] !== undefined && (
          <span className="context-menu-meta">
            {formatEngineeringValue(timeArray[sampleIdx], 's')}
          </span>
        )}
      </div>

      <button
        type="button"
        className="context-menu-item"
        disabled={sampleIdx === null}
        onClick={() => {
          if (sampleIdx !== null) {
            onPlaceCursor('A', sampleIdx);
            onSetActiveCursor('A');
          }
          onClose();
        }}
      >
        <IconCursors size={12} /> <span>Place Cursor A Here</span>
      </button>
      <button
        type="button"
        className="context-menu-item"
        disabled={sampleIdx === null}
        onClick={() => {
          if (sampleIdx !== null) {
            onPlaceCursor('B', sampleIdx);
            onSetActiveCursor('B');
          }
          onClose();
        }}
      >
        <IconCursors size={12} /> <span>Place Cursor B Here</span>
      </button>
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onClearCursors();
          onClose();
        }}
      >
        <span>✕ Clear Cursors</span>
      </button>

      <div className="context-menu-sep" />
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onResetZoom();
          onClose();
        }}
      >
        <IconFit size={12} /> <span>Zoom to Fit Full Waveform</span>
        <span className="context-menu-shortcut">2× Click</span>
      </button>
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onToggleYScaleMode();
          onClose();
        }}
      >
        <span>↕ Y-Axis Scale: {yScaleMode === 'auto' ? 'Auto (Switch Fixed)' : 'Fixed (Switch Auto)'}</span>
      </button>
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onAutoGroupSignals();
          onClose();
        }}
      >
        <IconAutoGroup size={12} /> <span>Auto-Group Signals (V→G1, I→G2, Ctrl→G3)</span>
      </button>

      <div
        className="context-menu-submenu-wrap"
        onMouseEnter={() => onLayoutSubmenuOpenChange(true)}
      >
        <button
          type="button"
          className="context-menu-item"
          onClick={() => onLayoutSubmenuOpenChange((prev) => !prev)}
        >
          <IconGrid2 size={12} /> <span>Graph Layout</span>
          <span className="context-menu-shortcut">▸</span>
        </button>
        {layoutSubmenuOpen && (
          <div className="context-menu-submenu">
            <button
              type="button"
              className="context-menu-item"
              onClick={() => {
                onSetScopeLayout('overlay');
                onClose();
              }}
            >
              <span>{effectiveDisplayLayout === 'overlay' ? '✓ ' : ''}1 Graph (Overlay)</span>
            </button>
            <button
              type="button"
              className="context-menu-item"
              onClick={() => {
                onSetScopeLayout('2-graphs');
                onClose();
              }}
            >
              <span>{effectiveDisplayLayout === '2-graphs' ? '✓ ' : ''}2 Graphs</span>
            </button>
            <button
              type="button"
              className="context-menu-item"
              onClick={() => {
                onSetScopeLayout('3-graphs');
                onClose();
              }}
            >
              <span>{effectiveDisplayLayout === '3-graphs' ? '✓ ' : ''}3 Graphs</span>
            </button>
            {!graphRegister && onDisplayLayoutChange && (
              <button
                type="button"
                className="context-menu-item"
                onClick={() => {
                  onDisplayLayoutChange('stacked');
                  onClose();
                }}
              >
                <span>{effectiveDisplayLayout === 'stacked' ? '✓ ' : ''}Stacked Lanes</span>
              </button>
            )}
          </div>
        )}
      </div>

      {(Boolean(graphRegister) || selectedScope !== 'all') && (
        <button
          type="button"
          className="context-menu-item"
          onClick={() => {
            onOpenChannelManager();
            onClose();
          }}
        >
          <IconPlus size={12} /> <span>Add / Manage Channels...</span>
        </button>
      )}

      <div className="context-menu-sep" />
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onSetDrawerTab((prev) => (prev === 'fft' ? null : 'fft'));
          onClose();
        }}
      >
        <IconFft size={12} /> <span>{drawerTab === 'fft' ? '✓ ' : ''}Toggle FFT Spectrum</span>
      </button>
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onSetDrawerTab((prev) => (prev === 'losses' ? null : 'losses'));
          onClose();
        }}
      >
        <IconLosses size={12} /> <span>{drawerTab === 'losses' ? '✓ ' : ''}Toggle Power & Losses</span>
      </button>
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onSetDrawerTab((prev) => (prev === 'metrics' ? null : 'metrics'));
          onClose();
        }}
      >
        <IconMetrics size={12} /> <span>{drawerTab === 'metrics' ? '✓ ' : ''}Toggle Statistics</span>
      </button>

      <div className="context-menu-sep" />
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onExportCsv();
          onClose();
        }}
      >
        <IconExport size={12} /> <span>Export CSV...</span>
      </button>
      <button
        type="button"
        className="context-menu-item"
        onClick={() => {
          onExportPng();
          onClose();
        }}
      >
        <IconExport size={12} /> <span>Export PNG...</span>
      </button>
    </div>
  );
}
