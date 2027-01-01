/**
 * Modal & Drawer Dialog for managing oscilloscope channels and signal bindings.
 * Allows engineers to browse all recorded circuit signals (voltages, currents, control states)
 * and bind them directly to the active oscilloscope instrument without drawing messy wires.
 *
 * Supports both a rich hierarchical Tree View (Power components with branch I/V/losses,
 * Nets, Control signals, and Thermal/Magnetic channels) and a traditional Flat View.
 */
import { useState, useMemo, useEffect, useRef } from 'react';
import type { EditorComponent, EditorWire } from '../model/types';
import { inferSignalUnit } from './charts/useChartInteractions';
import type { ScopeDisplayLayout } from '../model/constants';
import { resolveSignalGraph, defaultGraphForSignal } from './scopes';
import { type AvailableSignalMetadata } from '../model/componentSchema';
import { buildCleanSignalCatalog } from './signalCatalog';
import {
  IconAutoGroup,
  IconChevronDown,
  IconChevronRight,
  IconCurves,
  IconGrid1,
  IconGrid2,
  IconGrid3,
  IconInfo,
  IconLosses,
  IconMetrics,
  IconScope,
  IconSettings,
  IconStacked,
} from '../icons';

/**
 * Extracts pure net label from single-ended or differential virtual voltage signal.
 *
 * @param signalName SPICE-style signal name (e.g. 'V(load_p)', 'V(dc_pos|dc_neg)', 'load_p').
 * @returns Clean net identifier suitable for schematic net highlighting.
 */
export function extractNetName(signalName: string): string {
  const match = signalName.match(/^V\(([^|)]+)/);
  if (match) return match[1].trim();
  return signalName;
}

export interface ScopeChannelManagerProps {
  /** Whether the channel manager modal is open. */
  isOpen: boolean;
  /** Callback to close the modal. */
  onClose: () => void;
  /** Name of the active scope instrument (e.g. 'SCOPE', 'SCOPE.1'). */
  scopeName: string;
  /** List of signals currently assigned as channels to this scope. */
  assignedChannels: string[];
  /** Complete list of all recorded signals from the circuit simulation. */
  allAvailableSignals: string[];
  /** Color resolver for signals. */
  colorOf: (signalName: string) => string;
  /** Callback to add a signal as a new channel, with optional target subplot graph index. */
  onAddChannel: (signalName: string, targetGraph?: number) => void;
  /** Callback to remove a signal / channel. */
  onRemoveChannel: (signalName: string) => void;
  /** Optional callback to auto-add all voltage and current measurement probes. */
  onAutoAddProbes?: () => void;
  /** Optional callback to clear all assigned channels for this scope. */
  onClearChannels?: () => void;
  /** Current display layout mode. */
  displayLayout?: ScopeDisplayLayout;
  /** Callback to change display layout mode. */
  onDisplayLayoutChange?: (layout: ScopeDisplayLayout) => void;
  /** Signal to graph mapping dictionary. */
  signalGraphs?: Record<string, number>;
  /** Callback when signal graph assignment changes. */
  onSetSignalGraph?: (signalName: string, graphIndex: number) => void;
  /** Callback to auto-group signals by category. */
  onAutoGroupByCategory?: () => void;
  /** Optional circuit components for rich hierarchical tree view and virtual signal discovery. */
  components?: EditorComponent[];
  /** Optional circuit wires for net discovery. */
  wires?: EditorWire[];
  /** Optional hover callback to highlight a schematic component. */
  onHighlightComponent?: (componentName: string | null) => void;
  /** Optional hover callback to highlight an electrical net. */
  onHighlightNet?: (netLabelOrId: string | null) => void;
  /** Optional simulation results to verify which domain signals were actually recorded. */
  results?: Record<string, number[]> | null;
  /** Whether duplicate net aliases and unrecorded Ploss/Tj/Phi signals are hidden by default. */
  hideDuplicatesAndSpeculative?: boolean;
}

type SignalCategory = 'all' | 'voltages' | 'currents' | 'control';
type ViewMode = 'tree' | 'flat';

export function ScopeChannelManager({
  isOpen,
  onClose,
  scopeName,
  assignedChannels,
  allAvailableSignals,
  colorOf,
  onAddChannel,
  onRemoveChannel,
  onAutoAddProbes,
  onClearChannels,
  displayLayout = 'overlay',
  onDisplayLayoutChange,
  signalGraphs = {},
  onSetSignalGraph,
  onAutoGroupByCategory,
  components,
  wires,
  onHighlightComponent,
  onHighlightNet,
  results = null,
  hideDuplicatesAndSpeculative = true,
}: ScopeChannelManagerProps) {
  const [searchQuery, setSearchQuery] = useState('');
  const [viewMode, setViewMode] = useState<ViewMode>('tree');
  const [activeCategory, setActiveCategory] = useState<SignalCategory>('all');
  const [showAdvancedSignals, setShowAdvancedSignals] = useState(!hideDuplicatesAndSpeculative);
  const [targetSubplot, setTargetSubplot] = useState<'auto' | 1 | 2 | 3>('auto');
  const [collapsedSections, setCollapsedSections] = useState<Set<string>>(new Set());
  const [collapsedComponents, setCollapsedComponents] = useState<Set<string>>(new Set());

  useEffect(() => {
    setShowAdvancedSignals(!hideDuplicatesAndSpeculative);
  }, [hideDuplicatesAndSpeculative]);

  const modalRef = useRef<HTMLDivElement>(null);
  const searchInputRef = useRef<HTMLInputElement>(null);

  // Focus search input when modal opens
  useEffect(() => {
    if (isOpen) {
      setTimeout(() => searchInputRef.current?.focus(), 50);
    } else {
      setSearchQuery('');
    }
  }, [isOpen]);

  // Close on Escape key
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && isOpen) {
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, onClose]);

  const isMultiGraph = displayLayout === '2-graphs' || displayLayout === '3-graphs';

  const toggleSection = (sectionId: string) => {
    setCollapsedSections((prev) => {
      const next = new Set(prev);
      if (next.has(sectionId)) next.delete(sectionId);
      else next.add(sectionId);
      return next;
    });
  };

  const toggleComponent = (compName: string) => {
    setCollapsedComponents((prev) => {
      const next = new Set(prev);
      if (next.has(compName)) next.delete(compName);
      else next.add(compName);
      return next;
    });
  };

  const handleAdd = (signalName: string, explicitGraph?: number) => {
    let g: number | undefined;
    if (explicitGraph !== undefined) {
      g = explicitGraph;
    } else if (isMultiGraph) {
      if (targetSubplot === 'auto') {
        g = defaultGraphForSignal(signalName, displayLayout);
      } else {
        g = targetSubplot;
      }
    }
    onAddChannel(signalName, g);
  };

  // Compile unified, deduplicated signal metadata from components, wires, and simulation results
  const allSignalsMetadata = useMemo(
    () =>
      buildCleanSignalCatalog({
        components,
        wires,
        results,
        extraSignalNames: allAvailableSignals,
        assignedChannels,
        hideDuplicatesAndSpeculative: !showAdvancedSignals,
      }),
    [components, wires, results, allAvailableSignals, assignedChannels, showAdvancedSignals],
  );

  const signalUnitByName = useMemo(() => {
    const map = new Map<string, string>();
    for (const sig of allSignalsMetadata) {
      if (sig.unit) map.set(sig.name, sig.unit);
    }
    return map;
  }, [allSignalsMetadata]);

  const q = searchQuery.trim().toLowerCase();

  const matchesSignal = (sig: AvailableSignalMetadata) => {
    if (!q) return true;
    return (
      sig.name.toLowerCase().includes(q) ||
      sig.sourceDescription.toLowerCase().includes(q) ||
      Boolean(sig.componentName?.toLowerCase().includes(q))
    );
  };

  const sortPowerSignals = (a: AvailableSignalMetadata, b: AvailableSignalMetadata) => {
    const aCurrent = a.category === 'current' || a.name.startsWith('I(');
    const bCurrent = b.category === 'current' || b.name.startsWith('I(');
    if (aCurrent && !bCurrent) return -1;
    if (!aCurrent && bCurrent) return 1;

    const aVolt = a.category === 'voltage' || a.name.startsWith('V(');
    const bVolt = b.category === 'voltage' || b.name.startsWith('V(');
    if (aVolt && !bVolt) return -1;
    if (!aVolt && bVolt) return 1;

    return a.name.localeCompare(b.name);
  };

  // Group into hierarchical tree categories
  const treeData = useMemo(() => {
    const powerMap = new Map<string, AvailableSignalMetadata[]>();
    const nets: AvailableSignalMetadata[] = [];
    const control: AvailableSignalMetadata[] = [];
    const thermal: AvailableSignalMetadata[] = [];

    for (const sig of allSignalsMetadata) {
      if (sig.group === 'power') {
        const compName = sig.componentName || 'Circuit Elements';
        if (!powerMap.has(compName)) {
          powerMap.set(compName, []);
        }
        powerMap.get(compName)!.push(sig);
      } else if (sig.group === 'nets') {
        nets.push(sig);
      } else if (sig.group === 'thermal_magnetic') {
        thermal.push(sig);
      } else {
        control.push(sig);
      }
    }

    // Filter by search query
    const powerGroups: Array<{ componentName: string; signals: AvailableSignalMetadata[] }> = [];
    for (const [compName, sigs] of powerMap.entries()) {
      const compMatches = !q || compName.toLowerCase().includes(q);
      const matchingSigs = sigs.filter(matchesSignal);
      if (compMatches || matchingSigs.length > 0) {
        powerGroups.push({
          componentName: compName,
          signals: (compMatches && matchingSigs.length === 0 ? sigs : matchingSigs).sort(sortPowerSignals),
        });
      }
    }
    powerGroups.sort((a, b) => a.componentName.localeCompare(b.componentName));

    const filteredNets = components
      ? nets.filter(matchesSignal).sort((a, b) => a.name.localeCompare(b.name))
      : nets.filter(matchesSignal);
    const filteredControl = components
      ? control.filter(matchesSignal).sort((a, b) => a.name.localeCompare(b.name))
      : control.filter(matchesSignal);
    const filteredThermal = components
      ? thermal.filter(matchesSignal).sort((a, b) => a.name.localeCompare(b.name))
      : thermal.filter(matchesSignal);

    return {
      powerGroups,
      nets: filteredNets,
      control: filteredControl,
      thermal: filteredThermal,
      totalSignalsCount:
        powerGroups.reduce((acc, g) => acc + g.signals.length, 0) +
        filteredNets.length +
        filteredControl.length +
        filteredThermal.length,
    };
  }, [allSignalsMetadata, q]);

  // Flat view list
  const filteredFlatSignals = useMemo(() => {
    let pool = allSignalsMetadata;
    if (activeCategory === 'voltages') {
      pool = allSignalsMetadata.filter(
        (s) =>
          s.category === 'voltage' ||
          s.name.startsWith('V(') ||
          s.name.toLowerCase().startsWith('u_') ||
          s.name.toLowerCase().startsWith('v_'),
      );
    } else if (activeCategory === 'currents') {
      pool = allSignalsMetadata.filter(
        (s) => s.category === 'current' || s.name.startsWith('I(') || s.name.toLowerCase().startsWith('i_'),
      );
    } else if (activeCategory === 'control') {
      pool = allSignalsMetadata.filter((s) => s.category === 'control' || s.group === 'control');
    }
    return pool.filter(matchesSignal).sort((a, b) => a.name.localeCompare(b.name));
  }, [allSignalsMetadata, activeCategory, q]);

  if (!isOpen) return null;

  const renderSignalRow = (sig: AvailableSignalMetadata, isNested: boolean = false) => {
    const isAssigned = assignedChannels.includes(sig.name);
    const channelIdx = assignedChannels.indexOf(sig.name);
    const color = colorOf(sig.name);
    const unit = sig.unit ?? inferSignalUnit(sig.name);
    const currentG = isAssigned ? resolveSignalGraph(sig.name, displayLayout, signalGraphs) : undefined;

    return (
      <div
        key={sig.name}
        data-testid={`scope-signal-row-${sig.name}`}
        className={`scope-cm-signal-row${isNested ? ' nested' : ''}${isAssigned ? ' assigned' : ''}`}
      >
        <div className="scope-cm-signal-info">
          <span
            className="scope-cm-signal-dot"
            style={{
              backgroundColor: color,
              boxShadow: `0 0 6px ${color}80`,
            }}
          />
          <div className="scope-cm-signal-labels">
            <span className={`scope-cm-signal-name${isAssigned ? ' assigned' : ''}`}>
              {sig.name}
            </span>
            {unit && (
              <span className="scope-cm-signal-unit">
                {unit}
              </span>
            )}
            {sig.sourceDescription && (
              <span className="scope-cm-signal-desc" title={sig.sourceDescription}>
                {sig.sourceDescription}
              </span>
            )}
          </div>
        </div>

        <div className="scope-cm-signal-actions">
          {isAssigned ? (
            <>
              <span className="scope-cm-signal-ch-badge" style={{ color }}>
                CH{channelIdx + 1}
              </span>

              {isMultiGraph && (
                <div className="scope-cm-graph-pills">
                  {[1, 2, ...(displayLayout === '3-graphs' ? [3] : [])].map((g) => {
                    const isSelected = currentG === g;
                    return (
                      <button
                        key={g}
                        type="button"
                        onClick={() => onSetSignalGraph?.(sig.name, g)}
                        title={`Assign ${sig.name} to Graph ${g}`}
                        className={`scope-cm-graph-pill${isSelected ? ' active' : ''}`}
                      >
                        G{g}
                      </button>
                    );
                  })}
                </div>
              )}

              <button
                type="button"
                className="sim-mini-btn scope-cm-btn-remove"
                onClick={() => onRemoveChannel(sig.name)}
              >
                Remove
              </button>
            </>
          ) : (
            <>
              {isMultiGraph && (
                <div className="scope-cm-graph-pills">
                  {[1, 2, ...(displayLayout === '3-graphs' ? [3] : [])].map((g) => (
                    <button
                      key={g}
                      type="button"
                      className="sim-mini-btn scope-cm-btn-add-graph"
                      onClick={() => handleAdd(sig.name, g)}
                      title={`Add directly to Graph ${g}`}
                    >
                      + G{g}
                    </button>
                  ))}
                </div>
              )}
              <button
                type="button"
                className="sim-mini-btn scope-cm-btn-add"
                onClick={() => handleAdd(sig.name)}
              >
                + Add to Scope
              </button>
            </>
          )}
        </div>
      </div>
    );
  };

  return (
    <div
      className="modal-backdrop scope-cm-backdrop"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
      data-testid="scope-channel-manager-modal"
    >
      <div ref={modalRef} className="modal-card scope-cm-card">
        {/* Modal Header */}
        <div className="modal-header scope-cm-header">
          <div className="scope-cm-header-left">
            <IconScope size={18} />
            <div>
              <div className="scope-cm-title">
                Scope Channel Manager: {scopeName}
              </div>
              <div className="scope-cm-subtitle">
                Browse and bind component currents, voltages, net potentials, and control signals directly to the oscilloscope.
              </div>
            </div>
          </div>
          <button
            type="button"
            className="action-icon-btn scope-cm-close-btn"
            onClick={onClose}
            title="Close (Esc)"
          >
            ✕
          </button>
        </div>

        {/* Modal Body */}
        <div className="modal-body scope-cm-body">
          {/* Display Layout & Auto-Group Strip */}
          <div className="scope-cm-strip scope-cm-layout-strip">
            <div className="scope-cm-inline-group">
              <span className="scope-cm-strip-label">
                Display Layout:
              </span>
              {onDisplayLayoutChange && (
                <div className="segmented-control scope-cm-segmented">
                  <button
                    type="button"
                    className={`segmented-btn ${displayLayout === 'overlay' ? 'active' : ''}`}
                    onClick={() => onDisplayLayoutChange('overlay')}
                    title="Overlay all channels on 1 combined graph"
                  >
                    <IconGrid1 size={12} /> 1 Graph
                  </button>
                  <button
                    type="button"
                    className={`segmented-btn ${displayLayout === '2-graphs' ? 'active' : ''}`}
                    onClick={() => onDisplayLayoutChange('2-graphs')}
                    title="Split into 2 subplots (e.g. Voltages / Currents)"
                  >
                    <IconGrid2 size={12} /> 2 Graphs
                  </button>
                  <button
                    type="button"
                    className={`segmented-btn ${displayLayout === '3-graphs' ? 'active' : ''}`}
                    onClick={() => onDisplayLayoutChange('3-graphs')}
                    title="Split into 3 subplots (e.g. Voltages / Currents / Control)"
                  >
                    <IconGrid3 size={12} /> 3 Graphs
                  </button>
                  <button
                    type="button"
                    className={`segmented-btn ${displayLayout === 'stacked' ? 'active' : ''}`}
                    onClick={() => onDisplayLayoutChange('stacked')}
                    title="Stack each channel in its own individual lane"
                  >
                    <IconStacked size={12} /> Stacked
                  </button>
                </div>
              )}
            </div>

            {isMultiGraph && (
              <div className="scope-cm-inline-group">
                {onAutoGroupByCategory && (
                  <button
                    type="button"
                    className="sim-mini-btn scope-cm-mini-btn-icon"
                    onClick={onAutoGroupByCategory}
                    title="Automatically organize signals: Voltages -> Graph 1, Currents -> Graph 2, Control -> Graph 3"
                  >
                    <IconAutoGroup size={12} /> Auto-Group (V / I / Ctrl)
                  </button>
                )}

                <div className="scope-cm-inline-tight">
                  <span className="scope-cm-subplot-label">
                    Default Subplot:
                  </span>
                  <div className="segmented-control scope-cm-segmented">
                    <button
                      type="button"
                      className={`segmented-btn scope-cm-subplot-btn ${targetSubplot === 'auto' ? 'active' : ''}`}
                      onClick={() => setTargetSubplot('auto')}
                      title="Auto: Voltages to Graph 1, Currents to Graph 2, Control to Graph 3"
                    >
                      Auto
                    </button>
                    <button
                      type="button"
                      className={`segmented-btn scope-cm-subplot-btn ${targetSubplot === 1 ? 'active' : ''}`}
                      onClick={() => setTargetSubplot(1)}
                      title="Route added signals to Graph 1"
                    >
                      Graph 1
                    </button>
                    <button
                      type="button"
                      className={`segmented-btn scope-cm-subplot-btn ${targetSubplot === 2 ? 'active' : ''}`}
                      onClick={() => setTargetSubplot(2)}
                      title="Route added signals to Graph 2"
                    >
                      Graph 2
                    </button>
                    {displayLayout === '3-graphs' && (
                      <button
                        type="button"
                        className={`segmented-btn scope-cm-subplot-btn ${targetSubplot === 3 ? 'active' : ''}`}
                        onClick={() => setTargetSubplot(3)}
                        title="Route added signals to Graph 3"
                      >
                        Graph 3
                      </button>
                    )}
                  </div>
                </div>
              </div>
            )}
          </div>

          {/* Active Channels Strip */}
          <div className="scope-cm-strip">
            <div className="scope-cm-active-header">
              <span className="scope-cm-strip-label">
                Active Channels ({assignedChannels.length})
              </span>
              <div className="scope-cm-actions-row">
                {onAutoAddProbes && (
                  <button
                    type="button"
                    className="sim-mini-btn scope-cm-mini-btn-icon"
                    onClick={onAutoAddProbes}
                    title="Automatically add all measurement probes (voltmeters, ammeters) from the circuit"
                  >
                    <IconAutoGroup size={12} /> Auto-Add Probes
                  </button>
                )}
                {onClearChannels && assignedChannels.length > 0 && (
                  <button
                    type="button"
                    className="sim-mini-btn scope-cm-mini-btn-danger"
                    onClick={onClearChannels}
                    title="Remove all channels from this scope"
                  >
                    Clear All
                  </button>
                )}
              </div>
            </div>

            {assignedChannels.length === 0 ? (
              <div className="scope-cm-empty-active">
                No channels currently assigned. Select signals below or click "Auto-Add Probes".
              </div>
            ) : (
              <div className="scope-cm-chips-wrap">
                {assignedChannels.map((sig, idx) => {
                  const color = colorOf(sig);
                  const unit = signalUnitByName.get(sig) ?? inferSignalUnit(sig);
                  return (
                    <div
                      key={sig}
                      className="scope-cm-channel-chip"
                      style={{ borderColor: color }}
                    >
                      <span className="scope-cm-channel-badge" style={{ color }}>
                        CH{idx + 1}
                      </span>
                      <strong className="scope-cm-channel-name">{sig}</strong>
                      {unit && (
                        <span className="scope-cm-channel-unit">
                          [{unit}]
                        </span>
                      )}
                      {isMultiGraph && (
                        <div className="scope-cm-graph-pills-spaced">
                          {[1, 2, ...(displayLayout === '3-graphs' ? [3] : [])].map((g) => {
                            const currentG = resolveSignalGraph(sig, displayLayout, signalGraphs);
                            const isSelected = currentG === g;
                            return (
                              <button
                                key={g}
                                type="button"
                                onClick={() => onSetSignalGraph?.(sig, g)}
                                title={`Move ${sig} to Graph ${g}`}
                                className={`scope-cm-graph-pill scope-cm-graph-pill-lg${isSelected ? ' active' : ''}`}
                              >
                                G{g}
                              </button>
                            );
                          })}
                        </div>
                      )}
                      <button
                        type="button"
                        onClick={() => onRemoveChannel(sig)}
                        title={`Remove ${sig} from scope`}
                        className="scope-cm-chip-remove"
                      >
                        ✕
                      </button>
                    </div>
                  );
                })}
              </div>
            )}
          </div>

          {/* Search, View Mode Toggle, and Clean Filter */}
          <div className="scope-cm-filter-bar">
            <input
              ref={searchInputRef}
              type="text"
              className="prop-input scope-cm-search-input"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Filter signals (e.g. V(out), pwm, I(L.1))..."
            />

            <label
              className="scope-cm-advanced-label"
              title="Include duplicate wire aliases and unrecorded Ploss/Tj/Phi signals"
            >
              <input
                type="checkbox"
                data-testid="scope-show-advanced-signals"
                checked={showAdvancedSignals}
                onChange={(e) => setShowAdvancedSignals(e.target.checked)}
              />
              <span>Show advanced signals</span>
            </label>

            {/* View Mode Toggle: Tree View vs Flat View */}
            <div className="segmented-control scope-cm-segmented">
              <button
                type="button"
                className={`segmented-btn ${viewMode === 'tree' ? 'active' : ''}`}
                onClick={() => setViewMode('tree')}
                title="Hierarchical Tree View: Grouped by Power components, Nets, Control, and Thermal"
                data-testid="scope-picker-tree-view-btn"
              >
                <IconCurves size={12} /> Tree View
              </button>
              <button
                type="button"
                className={`segmented-btn ${viewMode === 'flat' ? 'active' : ''}`}
                onClick={() => setViewMode('flat')}
                title="Flat List View: Filterable list with category tabs"
                data-testid="scope-picker-flat-view-btn"
              >
                <IconStacked size={12} /> Flat View
              </button>
            </div>

            {/* Flat View Category Pills */}
            {viewMode === 'flat' && (
              <div className="segmented-control scope-cm-segmented">
                <button
                  type="button"
                  className={`segmented-btn ${activeCategory === 'all' ? 'active' : ''}`}
                  onClick={() => setActiveCategory('all')}
                >
                  All ({allSignalsMetadata.length})
                </button>
                <button
                  type="button"
                  className={`segmented-btn ${activeCategory === 'voltages' ? 'active' : ''}`}
                  onClick={() => setActiveCategory('voltages')}
                >
                  <IconLosses size={12} /> Voltages
                </button>
                <button
                  type="button"
                  className={`segmented-btn ${activeCategory === 'currents' ? 'active' : ''}`}
                  onClick={() => setActiveCategory('currents')}
                >
                  <IconCurves size={12} /> Currents
                </button>
                <button
                  type="button"
                  className={`segmented-btn ${activeCategory === 'control' ? 'active' : ''}`}
                  onClick={() => setActiveCategory('control')}
                >
                  <IconSettings size={12} /> Control
                </button>
              </div>
            )}
          </div>

          {/* Main Signal Picker Area */}
          <div className="scope-cm-signals-container" data-testid="scope-signals-container">
            {viewMode === 'tree' ? (
              // HIERARCHICAL TREE VIEW MODE
              treeData.totalSignalsCount === 0 ? (
                <div className="scope-cm-empty-state">
                  No circuit signals match "{searchQuery}"
                </div>
              ) : (
                <div className="scope-cm-tree-stack">
                  {/* 1. Power Components Section */}
                  {treeData.powerGroups.length > 0 && (
                    <div className="scope-cm-tree-section" data-testid="scope-tree-power-section">
                      <div
                        onClick={() => toggleSection('power')}
                        className={`scope-cm-section-header power${collapsedSections.has('power') ? ' collapsed' : ''}`}
                      >
                        <div className="scope-cm-section-title-group">
                          <span className="scope-cm-chevron">
                            {collapsedSections.has('power') ? <IconChevronRight size={12} /> : <IconChevronDown size={12} />}
                          </span>
                          <IconLosses size={14} />
                          <strong className="scope-cm-section-title">
                            Power Components
                          </strong>
                        </div>
                        <span className="scope-cm-section-count">
                          {treeData.powerGroups.length} component{treeData.powerGroups.length > 1 ? 's' : ''} (
                          {treeData.powerGroups.reduce((acc, g) => acc + g.signals.length, 0)} signals)
                        </span>
                      </div>

                      {!collapsedSections.has('power') && (
                        <div className="scope-cm-section-body scope-cm-section-body-power">
                          {treeData.powerGroups.map((group) => {
                            const isCompCollapsed = !q && collapsedComponents.has(group.componentName);
                            return (
                              <div
                                key={group.componentName}
                                className="scope-cm-comp-card"
                                onMouseEnter={() => onHighlightComponent?.(group.componentName)}
                                onMouseLeave={() => onHighlightComponent?.(null)}
                                data-testid={`scope-tree-comp-${group.componentName}`}
                              >
                                <div
                                  onClick={() => toggleComponent(group.componentName)}
                                  className={`scope-cm-comp-header${isCompCollapsed ? ' collapsed' : ''}`}
                                >
                                  <div className="scope-cm-section-title-group">
                                    <span className="scope-cm-chevron-sm">
                                      {isCompCollapsed ? <IconChevronRight size={11} /> : <IconChevronDown size={11} />}
                                    </span>
                                    <strong className="scope-cm-comp-name">
                                      {group.componentName}
                                    </strong>
                                  </div>
                                  <div className="scope-cm-comp-actions">
                                    <span className="scope-cm-section-count">
                                      {group.signals.length} signal{group.signals.length > 1 ? 's' : ''}
                                    </span>
                                    <button
                                      type="button"
                                      className="sim-mini-btn scope-cm-add-all-btn"
                                      onClick={(e) => {
                                        e.stopPropagation();
                                        group.signals.forEach((s) => {
                                          if (!assignedChannels.includes(s.name)) {
                                            handleAdd(s.name);
                                          }
                                        });
                                      }}
                                      title={`Add all signals for ${group.componentName} to scope`}
                                    >
                                      + Add all
                                    </button>
                                  </div>
                                </div>

                                {!isCompCollapsed && (
                                  <div className="scope-cm-comp-body">
                                    {group.signals.map((sig) => renderSignalRow(sig, true))}
                                  </div>
                                )}
                              </div>
                            );
                          })}
                        </div>
                      )}
                    </div>
                  )}

                  {/* 2. Nets & Circuit Nodes Section */}
                  {treeData.nets.length > 0 && (
                    <div className="scope-cm-tree-section" data-testid="scope-tree-nets-section">
                      <div
                        onClick={() => toggleSection('nets')}
                        className={`scope-cm-section-header nets${collapsedSections.has('nets') ? ' collapsed' : ''}`}
                      >
                        <div className="scope-cm-section-title-group">
                          <span className="scope-cm-chevron">
                            {collapsedSections.has('nets') ? <IconChevronRight size={12} /> : <IconChevronDown size={12} />}
                          </span>
                          <IconCurves size={14} />
                          <strong className="scope-cm-section-title">
                            Nets & Circuit Nodes
                          </strong>
                        </div>
                        <span className="scope-cm-section-count">
                          {treeData.nets.length} signal{treeData.nets.length > 1 ? 's' : ''}
                        </span>
                      </div>

                      {!collapsedSections.has('nets') && (
                        <div className="scope-cm-section-body">
                          {treeData.nets.map((sig) => (
                            <div
                              key={sig.name}
                              onMouseEnter={() => onHighlightNet?.(extractNetName(sig.name))}
                              onMouseLeave={() => onHighlightNet?.(null)}
                            >
                              {renderSignalRow(sig)}
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  )}

                  {/* 3. Control Signals Section */}
                  {treeData.control.length > 0 && (
                    <div className="scope-cm-tree-section" data-testid="scope-tree-control-section">
                      <div
                        onClick={() => toggleSection('control')}
                        className={`scope-cm-section-header control${collapsedSections.has('control') ? ' collapsed' : ''}`}
                      >
                        <div className="scope-cm-section-title-group">
                          <span className="scope-cm-chevron">
                            {collapsedSections.has('control') ? <IconChevronRight size={12} /> : <IconChevronDown size={12} />}
                          </span>
                          <IconSettings size={14} />
                          <strong className="scope-cm-section-title">
                            Control Signals
                          </strong>
                        </div>
                        <span className="scope-cm-section-count">
                          {treeData.control.length} signal{treeData.control.length > 1 ? 's' : ''}
                        </span>
                      </div>

                      {!collapsedSections.has('control') && (
                        <div className="scope-cm-section-body">
                          {treeData.control.map((sig) => (
                            <div
                              key={sig.name}
                              onMouseEnter={() => sig.componentName && onHighlightComponent?.(sig.componentName)}
                              onMouseLeave={() => sig.componentName && onHighlightComponent?.(null)}
                            >
                              {renderSignalRow(sig)}
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  )}

                  {/* 4. Thermal & Magnetic Section */}
                  {treeData.thermal.length > 0 && (
                    <div className="scope-cm-tree-section" data-testid="scope-tree-thermal-section">
                      <div
                        onClick={() => toggleSection('thermal_magnetic')}
                        className={`scope-cm-section-header thermal${collapsedSections.has('thermal_magnetic') ? ' collapsed' : ''}`}
                      >
                        <div className="scope-cm-section-title-group">
                          <span className="scope-cm-chevron">
                            {collapsedSections.has('thermal_magnetic') ? <IconChevronRight size={12} /> : <IconChevronDown size={12} />}
                          </span>
                          <IconMetrics size={14} />
                          <strong className="scope-cm-section-title">
                            Thermal & Magnetic
                          </strong>
                        </div>
                        <span className="scope-cm-section-count">
                          {treeData.thermal.length} signal{treeData.thermal.length > 1 ? 's' : ''}
                        </span>
                      </div>

                      {!collapsedSections.has('thermal_magnetic') && (
                        <div className="scope-cm-section-body">
                          {treeData.thermal.map((sig) => (
                            <div
                              key={sig.name}
                              onMouseEnter={() => sig.componentName && onHighlightComponent?.(sig.componentName)}
                              onMouseLeave={() => sig.componentName && onHighlightComponent?.(null)}
                            >
                              {renderSignalRow(sig)}
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  )}
                </div>
              )
            ) : (
              // FLAT LIST VIEW MODE
              filteredFlatSignals.length === 0 ? (
                <div className="scope-cm-empty-state-flat">
                  No circuit signals match "{searchQuery}"
                </div>
              ) : (
                filteredFlatSignals.map((sig) => renderSignalRow(sig))
              )
            )}
          </div>
        </div>

        {/* Modal Footer */}
        <div className="modal-footer scope-cm-footer">
          <div className="scope-cm-footer-hint">
            <IconInfo size={13} />
            <span>Signals are resolved by simulation engine without needing physical meters on schematic canvas.</span>
          </div>

          <button type="button" className="modal-btn primary" onClick={onClose}>
            Done
          </button>
        </div>
      </div>
    </div>
  );
}
