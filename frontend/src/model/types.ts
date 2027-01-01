/**
 * Types mirroring the REST JSON data models of the gecko-rest-api
 * editing, persistence, and simulation endpoints.
 */

import type { Orientation, LkComponentType, ControlComponentType, SpecialComponentType } from './constants';

/**
 * 2D cartesian coordinate point in integer grid raster units (or canvas pixels when explicitly noted).
 */
export interface Point {
  /** X coordinate (grid units or pixels). */
  x: number;
  /** Y coordinate (grid units or pixels). */
  y: number;
}

/**
 * Coordinate pair tuple [x, y] in grid raster units.
 */
export type PointTuple = [x: number, y: number];

/**
 * Catalog entry describing an available component archetype in GeckoCIRCUITS.
 */
export interface CatalogEntry {
  /** Numeric component type ID. */
  type: number | LkComponentType | ControlComponentType | SpecialComponentType;
  /** Canonical component class name (e.g., "Resistor", "Voltmeter"). */
  name: string;
  /** Domain family: 'LK' (electric), 'CONTROL' (signal/control), or 'THERMAL'. */
  family: string;
}

/**
 * In-memory representation of a schematic circuit component on the canvas.
 */
export interface EditorComponent {
  /** Numeric component type ID (from LK, CONTROL, or SPECIAL catalogs). */
  type: number | LkComponentType | ControlComponentType | SpecialComponentType;
  /** Unique instance name in the circuit (e.g., "R.1", "D.2", "SCOPE.1"). */
  name: string;
  /** Backend uniqueObjectIdentifier; reference-style couplings (LK_M) point at these. */
  uid?: number;
  /** Domain family ('LK', 'CONTROL', 'THERMAL'). */
  family: string;
  /** Center position [x, y] in integer grid raster units. */
  position: number[] | PointTuple;
  /** Spatial rotation code (501: SOUTH_NORTH, 502: WEST_EAST, 503: NORTH_SOUTH, 504: EAST_WEST). */
  orientation: number | Orientation;
  /** Component parameter dictionary keyed by parameter name. */
  parameters: Record<string, number | string | boolean>;
  /** Net labels attached to input terminals. */
  inputLabels: string[];
  /** Net labels attached to output terminals. */
  outputLabels: string[];
  /** Optional legacy inputs array. */
  inputs?: unknown[];
}

/**
 * In-memory representation of a schematic electrical or control connection wire.
 */
export interface EditorWire {
  /** Sequential wire index in the schematic wire list. */
  index: number;
  /** Domain type (typically 'LK' or 'CONTROL'). */
  type: string;
  /** User-assigned net label, or SENTINEL_UNSET ('NIX_NIX_NIX') if unassigned. */
  label: string;
  /** Array of dense integer grid raster points [x, y] traversed by this wire. */
  points: number[][];
}

/**
 * Circuit simulation default solver and time parameters.
 */
export interface SimulationDefaults {
  /** Numerical integration step size in seconds (e.g., 1e-6 for 1µs). */
  timeStep: number;
  /** Simulation end / duration time in seconds (e.g., 0.05 for 50ms). */
  duration: number;
  /** Solver integration method (e.g., 'TRAPEZOIDAL', 'EULER', 'GEAR'). */
  solverType: string;
  /** Signal names selected for recording during simulation. */
  signals: string[];
}

/**
 * User-edited simulation run settings in their displayed (engineering-notation)
 * string form. Lives in the editor state so the settings survive workspace tab
 * switches and panel remounts; null means "follow the circuit's defaults".
 */
export interface SimRunSettings {
  /** Simulation duration string, e.g. "5m" or "0.01". */
  tEnd: string;
  /** Time step string, e.g. "500n" or "1e-6". */
  dt: string;
  /** Solver integration method, e.g. "backward-euler". */
  solver: string;
  /** Optional recording start time string (e.g. "10m"); blank records from 0. */
  recordStartTime?: string;
  /** Optional max recorded waveform points string (e.g. "200000"); blank uses backend default. */
  maxPoints?: string;
  /** Optional wall-clock timeout in seconds string (e.g. "600"); blank uses backend default (120 s). */
  timeoutSeconds?: string;
}

export type GraphCount = 1 | 2 | 3;
export type ScopeYScaleMode = 'auto' | 'fixed';

/**
 * Project-level oscilloscope / graph view register configuration.
 */
export interface GraphRegister {
  /** Stable unique ID within the project (e.g. "osci_1", "osci_2"). */
  id: string;
  /** User-facing tab title (e.g. "Osci 1", "Converter Waveforms"). */
  name: string;
  /** Number of stacked graphs in this view: 1, 2, or 3. */
  numGraphs: GraphCount;
  /** Ordered list of selected signal labels displayed in this register. */
  signals: string[];
  /** Maps signal label -> graph index (1, 2, or 3). Defaults to 1 if omitted. */
  signalGraphs: Record<string, 1 | 2 | 3>;
  /** Signals temporarily muted/hidden via eye-toggle in the legend/sidebar. */
  hiddenSignals: string[];
  /** Y-axis scaling mode ('auto' | 'fixed'). */
  yScaleMode: ScopeYScaleMode;
  /** Whether measurement cursors A & B are active on this register. */
  cursorsEnabled: boolean;
  /** Optional default visible time window start in seconds (null/undefined = fit full run). */
  defaultTStart?: number | null;
  /** Optional default visible time window end in seconds (null/undefined = fit full run). */
  defaultTEnd?: number | null;
}

/**
 * Complete snapshot of a circuit's editor model serialized by the REST backend.
 */
export interface EditorSnapshot {
  /** Unique session circuit ID allocated by the backend. */
  circuitId: string;
  /** Monotonically increasing revision version of the model. */
  modelVersion: number;
  /** Source file name (e.g., "buck_converter.ipes"). */
  filename: string;
  /** Full disk path of the opened .ipes file when available (desktop mode). */
  filePath?: string | null;
  /** Pixels per grid unit (DPIX scale, default 10). */
  dpix: number;
  /** Worksheet standard size string (e.g., "A4_LANDSCAPE"). */
  worksheetSize?: string;
  /** Canvas width in grid units. */
  sheetWidth?: number;
  /** Canvas height in grid units. */
  sheetHeight?: number;
  /** Array of all components in the circuit. */
  components: EditorComponent[];
  /** Optional legacy connection alias for wires. */
  connections?: EditorWire[];
  /** Array of all connection wires in the circuit. */
  wires?: EditorWire[];
  /** Default simulation configuration parameters for this circuit. */
  simulationDefaults?: SimulationDefaults;
  /** Project-level oscilloscope / graph view registers. */
  graphRegisters?: GraphRegister[];
}

/**
 * Server-sent change or mutation message dispatched over REST or WebSocket.
 */
export interface ChangeMessage {
  /** Circuit session ID. */
  circuitId: string;
  /** Revision version resulting from this mutation. */
  modelVersion: number;
  /** Operation descriptor ('createComponent', 'patchComponent', 'deleteComponent', etc.). */
  operation: string;
  /** Payload associated with this operation. */
  payload?: unknown;
  /** Optional script compile error returned when patching CTRL_SCRIPT / JAVA_FUNCTION blocks. */
  compileError?: string | null;
}

/** Payload of createComponent/patchComponent change messages. */
export interface ComponentPayload {
  type: number | LkComponentType | ControlComponentType;
  name: string;
  domain: string;
  /** Backend uniqueObjectIdentifier; reference-style couplings (LK_M) point at these. */
  uid?: number;
  position: number[];
  orientation: number | Orientation;
  parameters: Record<string, number | string | boolean>;
}

/** Payload of createConnection/patchConnection change messages. */
export interface WirePayload {
  index: number;
  type: string;
  label: string;
  points: number[][];
}

/** Parameters required to spawn a new component on the schematic. */
export interface ComponentCreate {
  family: string;
  type: number | LkComponentType | ControlComponentType;
  name?: string;
  x: number;
  y: number;
  orientation?: number | Orientation;
  parameters?: Record<string, number | string | boolean>;
}

/** Delta patch payload applied to an existing component. */
export interface ComponentPatch {
  x?: number;
  y?: number;
  orientation?: number | Orientation;
  newName?: string;
  parameters?: Record<string, number | string | boolean>;
}

/** Parameters required to instantiate a new connection wire. */
export interface ConnectionCreate {
  type: string;
  points: number[][];
  label?: string;
}

/** Delta patch payload applied to an existing connection wire. */
export interface ConnectionPatch {
  points?: number[][];
  label?: string;
}

/** Simulation execution request payload. */
export interface SimulationRequest {
  circuitId?: string;
  base64Circuit?: string;
  circuitFile?: string;
  simulationTime?: number;
  timeStep?: number;
  solverType?: string;
  /** "legacy" runs the original file in the classic engine via RMI. */
  backend?: string;
  parameters?: Record<string, number>;
  signals?: string[];
  /** Script debug breakpoints active from the first step: block name to 1-based source lines. */
  breakpoints?: Record<string, number[]>;
  /** Optional upper bound on recorded waveform rows (default 50,000, max 2,000,000). */
  maxPoints?: number;
  /** Optional start time in seconds for waveform recording (default 0.0). */
  recordStartTime?: number;
  /** Optional wall-clock timeout budget in seconds (default 120, max 3600). */
  timeoutSeconds?: number;
}

/** Valid execution status state machine states for simulation runs. */
export const VALID_SIMULATION_STATUSES = [
  'PENDING',
  'RUNNING',
  'PAUSED',
  'COMPLETED',
  'TIMED_OUT',
  'FAILED',
  'CANCELLED',
] as const;

/** Execution status state machine states for simulation runs. */
export type SimulationStatus = (typeof VALID_SIMULATION_STATUSES)[number];

/** Runtime type guard checking if a string is a valid SimulationStatus. */
export function isValidSimulationStatus(value: unknown): value is SimulationStatus {
  return typeof value === 'string' && (VALID_SIMULATION_STATUSES as readonly string[]).includes(value);
}

/** Reproducibility metadata attached to simulation responses. */
export interface SimulationMetadata {
  circuitHash?: string;
  engineVersion?: string;
  jdkVersion?: string;
  solverType?: string;
  dt?: number;
  tEnd?: number;
}

/** Simulation progress and result payload returned by backend endpoints. */
export interface SimulationResponse {
  simulationId: string;
  status: SimulationStatus;
  progress?: number;
  errorMessage?: string;
  results?: Record<string, number[]>;
  signalNames?: string[];
  sampleCount?: number;
  metadata?: SimulationMetadata;
  executionTimeMs?: number;
  /** Non-fatal engine warnings (component types skipped during simulation). */
  warnings?: string[];
  /** True when the simulation retained its solver state and can be resumed or extended. */
  canContinue?: boolean;
  /** Last simulated time reached in seconds. */
  simulatedTime?: number;
  /** Requested target end time in seconds for this run/continuation. */
  targetTime?: number;
  progressDetails?: {
    currentStep: number;
    totalSteps: number;
    currentTime: number;
    endTime: number;
  };
}
