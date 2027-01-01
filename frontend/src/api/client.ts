/**
 * REST and WebSocket client for the GeckoCIRCUITS REST API (gecko-rest-api).
 *
 * Implements typed fetch wrappers, error wrapping, circuit persistence,
 * server-sent events (SSE) for simulation progress, and STOMP-over-WebSocket
 * live schematic synchronization.
 */

import { isDesktop, saveFileNative } from '../desktop';
import type {
  CatalogEntry,
  ChangeMessage,
  ComponentCreate,
  ComponentPatch,
  ConnectionCreate,
  ConnectionPatch,
  EditorSnapshot,
  GraphRegister,
  SimulationRequest,
  SimulationResponse,
} from '../model/types';

/** Size in bytes of chunks processed during binary-to-base64 conversion. */
const BASE64_CHUNK_SIZE = 0x8000;

/** Initial reconnection backoff delay for WebSockets in milliseconds. */
const INITIAL_WS_RECONNECT_DELAY_MS = 1000;

/** Maximum reconnection backoff delay for WebSockets in milliseconds. */
const MAX_WS_RECONNECT_DELAY_MS = 15000;

/**
 * Custom error thrown when a REST API endpoint responds with a non-2xx status code.
 */
export class ApiError extends Error {
  constructor(
    message: string,
    public readonly status: number,
    public readonly endpoint: string,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

/**
 * Backend origin injected by the desktop shell via initialization script
 * (window.__GECKO_BACKEND__, e.g. "http://127.0.0.1:54321"). Empty string
 * denotes same-origin, which is what standard web browser deployments use.
 */
export function backendOrigin(): string {
  return (globalThis as { __GECKO_BACKEND__?: string }).__GECKO_BACKEND__ ?? '';
}

/**
 * Base URL for the GeckoCIRCUITS REST API v1 endpoints.
 * Evaluated dynamically to accommodate late injection from the desktop shell.
 */
export function apiBase(): string {
  return backendOrigin() + '/gecko/api/v1';
}

/**
 * Performs an HTTP request against the Gecko REST API, parsing JSON or text responses.
 *
 * @template T Expected response body type
 * @param path Endpoint path relative to `/gecko/api/v1`
 * @param init Standard RequestInit options (method, headers, body, signal)
 * @returns Parsed response body
 * @throws {ApiError} When response status is outside the 2xx range
 */
/** Message prefix used when the backend cannot be reached at all (network-level failure). */
export const ENGINE_UNREACHABLE_PREFIX = 'Cannot reach the GeckoCIRCUITS simulation engine';

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const url = apiBase() + path;
  let response: Response;
  try {
    response = await fetch(url, {
      headers: { 'Content-Type': 'application/json' },
      ...init,
    });
  } catch (err) {
    // fetch() rejects with an opaque "Failed to fetch" when the server is down,
    // blocked or the connection dropped. Translate into an actionable message.
    if (err instanceof TypeError) {
      const origin = backendOrigin() || 'this host';
      throw new ApiError(
        `${ENGINE_UNREACHABLE_PREFIX} at ${origin} (${err.message}). ` +
          'The backend is not running or the connection was lost — start/restart the engine and try again. ' +
          'Your circuit itself was not found to be faulty.',
        0,
        path,
      );
    }
    throw err;
  }
  if (!response.ok) {
    throw new ApiError(await errorMessage(response), response.status, path);
  }
  const contentType = response.headers.get('content-type') ?? '';
  if (!contentType.includes('json')) {
    return (await response.text()) as unknown as T;
  }
  try {
    return (await response.json()) as T;
  } catch (err) {
    if (err instanceof SyntaxError) {
      throw new ApiError(
        `Invalid or truncated JSON response from ${path} (${err.message}). ` +
          'If this happened during simulation, the time step (dt) may be much too small for the duration (t_end), producing an oversized waveform payload — click "⚡ Auto" or increase dt.',
        response.status,
        path,
      );
    }
    throw err;
  }
}

/**
 * Extracts a descriptive error message string from a failed HTTP response,
 * supporting RFC-7807 `application/problem+json` payloads (`detail`, `errorCode`)
 * as well as legacy `{ message }` / `{ error }` JSON responses.
 */
async function errorMessage(response: Response): Promise<string> {
  try {
    const body = (await response.json()) as {
      detail?: unknown;
      message?: unknown;
      error?: unknown;
      errorCode?: unknown;
      fieldErrors?: unknown;
    };
    const detail = typeof body.detail === 'string' && body.detail.trim() !== '' ? body.detail : undefined;
    const message = typeof body.message === 'string' && body.message.trim() !== '' ? body.message : undefined;
    const fallbackError = typeof body.error === 'string' && body.error.trim() !== '' ? body.error : undefined;
    let text = detail ?? message ?? fallbackError ?? `HTTP ${response.status}`;
    if (body.fieldErrors && typeof body.fieldErrors === 'object' && !Array.isArray(body.fieldErrors)) {
      const fields = Object.entries(body.fieldErrors as Record<string, unknown>)
        .filter(([, v]) => typeof v === 'string' && v.trim() !== '')
        .map(([k, v]) => `${k}: ${String(v)}`);
      if (fields.length > 0) {
        text = `${text} (${fields.join('; ')})`;
      }
    }
    const errorCode =
      typeof body.errorCode === 'string' && body.errorCode.trim() !== '' ? body.errorCode.trim() : undefined;
    return errorCode ? `${text} [${errorCode}]` : text;
  } catch {
    return `HTTP ${response.status}`;
  }
}

/**
 * Retrieves the catalog of available component types supported by the server engine.
 */
export function getCatalog(): Promise<{ types: CatalogEntry[] }> {
  return request('/circuits/catalog');
}

/**
 * Engine/application version reported by the backend health endpoint.
 * The value is kept in sync with the release tag by scripts/desktop/set-version.py
 * (application.properties app.version), so the GUI shows exactly what was shipped.
 * Resolves to null instead of throwing so callers can hide the version badge
 * when the engine is unreachable.
 */
export async function getEngineVersion(): Promise<string | null> {
  try {
    const response = await fetch(backendOrigin() + '/gecko/api/health', { cache: 'no-store' });
    if (!response.ok) return null;
    const body = (await response.json()) as { version?: unknown };
    return typeof body.version === 'string' && body.version.trim() !== '' ? body.version : null;
  } catch {
    return null;
  }
}

/**
 * Fetches the complete editor model snapshot for an active circuit session.
 *
 * @param circuitId Unique circuit session identifier
 */
export function getEditorModel(circuitId: string): Promise<EditorSnapshot> {
  return request(`/circuits/${circuitId}/model`);
}

/**
 * Uploads a local .ipes file (gzip compressed or plain ASCII) and returns a new session circuit ID.
 *
 * @param file File object from browser file input or drag-and-drop
 */
export async function uploadIpes(file: File): Promise<string> {
  const content = await fileToBase64(file);
  return uploadIpesBase64(content, file.name);
}

/**
 * Uploads raw ASCII or Base64 string content and returns a new session circuit ID.
 *
 * @param content String content of .ipes file
 * @param filename File name descriptor (defaults to 'circuit.ipes')
 */
export async function uploadIpesString(
  content: string,
  filename = 'circuit.ipes',
  filePath?: string | null,
): Promise<string> {
  return uploadIpesBase64(toBase64(new TextEncoder().encode(content)), filename, filePath);
}

/**
 * Updates the backend's stored disk `filePath` for a loaded circuit (e.g. after
 * Save As in desktop mode) so relative NativeC library paths resolve immediately.
 */
export async function updateCircuitFilePath(circuitId: string, filePath: string): Promise<void> {
  await request(`/circuits/${encodeURIComponent(circuitId)}/file-path`, {
    method: 'PATCH',
    body: JSON.stringify({ filePath }),
  });
}

/**
 * Uploads a Base64-encoded .ipes file payload and initializes an editor model session.
 *
 * @param base64Content Base64 encoded file data
 * @param filename File name descriptor
 */
export async function uploadIpesBase64(
  base64Content: string,
  filename: string,
  filePath?: string | null,
): Promise<string> {
  const payload: { content: string; filename: string; filePath?: string } = {
    content: base64Content,
    filename,
  };
  if (filePath) {
    payload.filePath = filePath;
  }
  const body = JSON.stringify(payload);
  const response = await fetch(apiBase() + '/circuits/parse', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body,
  });
  if (!response.ok) {
    throw new ApiError(await errorMessage(response), response.status, '/circuits/parse');
  }
  const json = (await response.json()) as { circuitId?: string; errorMessage?: string };
  if (json.errorMessage) {
    throw new ApiError(json.errorMessage, response.status, '/circuits/parse');
  }
  return json.circuitId!;
}

/**
 * Stages a compiled NativeC shared library (.dll / .so / .dylib) for the active
 * circuit session so browser-opened circuits can resolve relative library filenames.
 */
export async function uploadNativeLibrary(
  circuitId: string,
  filename: string,
  base64Content: string,
): Promise<{ status: string; circuitId: string; filename: string }> {
  return request(`/circuits/${encodeURIComponent(circuitId)}/native-library`, {
    method: 'POST',
    body: JSON.stringify({ filename, content: base64Content }),
  });
}

/**
 * Instantiates a new component on the schematic canvas.
 *
 * @param circuitId Active circuit ID
 * @param component Component placement specifications
 */
export function createComponent(circuitId: string, component: ComponentCreate): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/components`, { method: 'POST', body: JSON.stringify(component) });
}

/**
 * Updates parameters, orientation, or coordinates of an existing component.
 *
 * @param circuitId Active circuit ID
 * @param name Component instance name (e.g. "R.1")
 * @param patch Patch parameters
 */
export function patchComponent(
  circuitId: string,
  name: string,
  patch: ComponentPatch,
): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/components/${encodeURIComponent(name)}`, {
    method: 'PATCH',
    body: JSON.stringify(patch),
  });
}

/**
 * Removes a component from the schematic canvas.
 *
 * @param circuitId Active circuit ID
 * @param name Component instance name
 */
export function deleteComponent(circuitId: string, name: string): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/components/${encodeURIComponent(name)}`, { method: 'DELETE' });
}

/**
 * Creates a new wire connection between coordinates.
 *
 * @param circuitId Active circuit ID
 * @param wire Connection definition
 */
export function createConnection(circuitId: string, wire: ConnectionCreate): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/connections`, { method: 'POST', body: JSON.stringify(wire) });
}

/**
 * Updates routing coordinates or net label of an existing wire connection.
 *
 * @param circuitId Active circuit ID
 * @param index Wire index in circuit connections list
 * @param patch Wire patch specifications
 */
export function patchConnection(
  circuitId: string,
  index: number,
  patch: ConnectionPatch,
): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/connections/${index}`, {
    method: 'PATCH',
    body: JSON.stringify(patch),
  });
}

/**
 * Deletes a circuit session from memory on the backend.
 *
 * @param circuitId Circuit ID to remove
 */
export async function deleteCircuit(circuitId: string): Promise<void> {
  await fetch(apiBase() + `/circuits/${circuitId}`, { method: 'DELETE' });
}

/**
 * Deletes a wire connection by its index.
 *
 * @param circuitId Active circuit ID
 * @param index Wire index in circuit connections list
 */
export function deleteConnection(circuitId: string, index: number): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/connections/${index}`, { method: 'DELETE' });
}

/**
 * Persists the complete list of oscilloscope / graph view registers for an active circuit session.
 *
 * @param circuitId Active circuit ID
 * @param registers Array of graph registers
 */
export function setGraphRegisters(circuitId: string, registers: GraphRegister[]): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/graph-registers`, {
    method: 'PUT',
    body: JSON.stringify(registers),
  });
}

/**
 * Assigns a net label directly to a component terminal node.
 *
 * @param circuitId Active circuit ID
 * @param componentName Target component name
 * @param terminalIndex Zero-based terminal index
 * @param side Terminal port side ('x' for input, 'y' for output)
 * @param label Assigned net label string
 */
export function setNodeLabel(
  circuitId: string,
  componentName: string,
  terminalIndex: number,
  side: 'x' | 'y',
  label: string,
): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/nodes/${encodeURIComponent(componentName)}`, {
    method: 'PUT',
    body: JSON.stringify({ terminalIndex, side, label }),
  });
}

/**
 * Removes a terminal net label entirely, shifting the labels above it down so
 * the terminal label array shrinks by one (e.g. dropping a scope channel).
 *
 * @param circuitId Active circuit ID
 * @param componentName Target component name
 * @param terminalIndex Zero-based terminal index to remove
 * @param side Terminal port side ('x' for input, 'y' for output)
 */
export function removeNodeLabel(
  circuitId: string,
  componentName: string,
  terminalIndex: number,
  side: 'x' | 'y',
): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/nodes/${encodeURIComponent(componentName)}`, {
    method: 'PUT',
    body: JSON.stringify({ terminalIndex, side, label: '', remove: true }),
  });
}

/**
 * Reverts the most recent model mutation on the server.
 *
 * @param circuitId Active circuit ID
 */
export function undo(circuitId: string): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/undo`, { method: 'POST' });
}

/**
 * Re-applies the most recently reverted model mutation on the server.
 *
 * @param circuitId Active circuit ID
 */
export function redo(circuitId: string): Promise<ChangeMessage> {
  return request(`/circuits/${circuitId}/redo`, { method: 'POST' });
}

/** Reads whether external MCP edits are paused for the given circuit. */
export function getAiLock(circuitId: string): Promise<{ circuitId: string; locked: boolean }> {
  return request(`/circuits/${circuitId}/ai-lock`);
}

/** Pauses or resumes external MCP edits for the given circuit. */
export function setAiLock(
  circuitId: string,
  locked: boolean,
): Promise<{ circuitId: string; locked: boolean }> {
  return request(`/circuits/${circuitId}/ai-lock`, {
    method: 'PUT',
    body: JSON.stringify({ locked }),
  });
}

/**
 * Exports and downloads the circuit as a .ipes file.
 * Uses native desktop file dialogs when hosted inside Tauri, or browser Blob download otherwise.
 *
 * @param circuitId Active circuit ID
 * @param filename Suggested download file name
 */
export async function downloadIpes(circuitId: string, filename: string): Promise<void> {
  const response = await fetch(apiBase() + `/circuits/${circuitId}/ipes`);
  if (!response.ok) {
    throw new ApiError(await errorMessage(response), response.status, `/circuits/${circuitId}/ipes`);
  }
  const blob = await response.blob();
  const name = filename.endsWith('.ipes') ? filename : filename + '.ipes';
  if (isDesktop()) {
    await saveFileNative(toBase64(new Uint8Array(await blob.arrayBuffer())), name);
    return;
  }
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  URL.revokeObjectURL(url);
}

// ========== Analysis Endpoints ==========

export interface FourierRequest {
  signalName?: string;
  data: number[];
  sampleRate: number;
  startTime?: number;
  endTime?: number;
}

export interface FourierResult {
  baseFrequency: number;
  harmonics: number;
  signalName: string;
  anCoefficients: number[];
  bnCoefficients: number[];
  cnAmplitudes: number[];
  jnPhases: number[];
  dcComponent: number;
  fundamentalAmplitude: number;
  fundamentalPhaseDegrees: number;
}

/**
 * Computes Fourier harmonic decomposition (An/Bn/Cn/Jn) of a signal window.
 *
 * @param req Signal data and sample rate configuration
 * @param harmonics Number of harmonics to decompose
 */
export function computeFourier(req: FourierRequest, harmonics: number): Promise<FourierResult> {
  return request(`/analysis/fourier?harmonics=${harmonics}`, {
    method: 'POST',
    body: JSON.stringify(req),
  });
}

export interface Cispr16Result {
  signalName: string;
  useBlackman: boolean;
  baseFrequency: number;
  sampleCount: number;
  frequencies: number[];
  magnitudesVolts: number[];
  magnitudesDbuv: number[];
}

/**
 * Computes CISPR-16 conducted-EMI FFT spectrum (RMS volts and dBµV).
 */
export function computeCispr16(req: FourierRequest, useBlackman = false): Promise<Cispr16Result> {
  return request(`/analysis/cispr16?useBlackman=${useBlackman}`, {
    method: 'POST',
    body: JSON.stringify(req),
  });
}

// ========== Simulation Endpoints ==========

/**
 * Submits a circuit simulation task to the backend engine.
 *
 * @param req Simulation parameters, solver choice, and signals
 */
export function submitSimulation(req: SimulationRequest): Promise<SimulationResponse> {
  return request('/simulations', {
    method: 'POST',
    body: JSON.stringify(req),
  });
}

/**
 * Queries current status and execution metrics of an active or completed simulation.
 *
 * @param simulationId Simulation run ID
 * @param options Optional flags; set `includeResults: false` to omit waveform arrays during polling
 */
export function getSimulation(
  simulationId: string,
  options?: { includeResults?: boolean },
): Promise<SimulationResponse> {
  const query = options?.includeResults === false ? '?includeResults=false' : '';
  return request(`/simulations/${simulationId}${query}`);
}

/**
 * Retrieves calculated signal waveforms for a completed simulation (JSON format).
 *
 * @param simulationId Simulation run ID
 * @returns Signal dictionary mapping signal name to array of numeric sample values
 */
export function getSimulationResults(simulationId: string): Promise<Record<string, number[]>> {
  return request(`/simulations/${simulationId}/results`);
}

/** Options for fetching binary GCKW v1 waveforms. */
export interface BinaryWaveformOptions {
  signals?: string[];
  tStart?: number;
  tEnd?: number;
  maxPoints?: number;
  precision?: 'f32' | 'f64';
}

/** Decoded GCKW v1 little-endian binary waveform payload. */
export interface BinaryWaveformResult {
  signals: string[];
  sampleCount: number;
  originalSampleCount: number;
  decimated: boolean;
  precision: 'f32' | 'f64';
  data: Record<string, Float32Array | Float64Array>;
}

const GCKW_FIXED_HEADER_BYTES = 24;
const GCKW_FORMAT_VERSION = 1;
const GCKW_FLAG_DECIMATED = 1;
const HOST_IS_LITTLE_ENDIAN =
  new Uint16Array(new Uint8Array([1, 0]).buffer)[0] === 1;

/**
 * Decodes a GCKW v1 little-endian binary waveform payload into typed arrays.
 * Payload columns start on an 8-byte boundary, enabling zero-copy Float32Array /
 * Float64Array views on little-endian hosts.
 */
export function decodeBinaryWaveforms(buffer: ArrayBuffer): BinaryWaveformResult {
  if (buffer.byteLength < GCKW_FIXED_HEADER_BYTES) {
    throw new Error(`Invalid GCKW binary payload: truncated header (${buffer.byteLength} bytes)`);
  }
  const view = new DataView(buffer);
  const magic = String.fromCharCode(
    view.getUint8(0),
    view.getUint8(1),
    view.getUint8(2),
    view.getUint8(3),
  );
  if (magic !== 'GCKW') {
    throw new Error(`Invalid GCKW binary payload: unexpected magic "${magic}"`);
  }
  const version = view.getUint16(4, true);
  if (version !== GCKW_FORMAT_VERSION) {
    throw new Error(`Unsupported GCKW binary format version: ${version}`);
  }
  const precisionByte = view.getUint8(6);
  if (precisionByte !== 0 && precisionByte !== 1) {
    throw new Error(`Unsupported GCKW precision code: ${precisionByte}`);
  }
  const isF64 = precisionByte === 1;
  const precision: 'f32' | 'f64' = isF64 ? 'f64' : 'f32';
  const flags = view.getUint8(7);
  const decimated = (flags & GCKW_FLAG_DECIMATED) !== 0;
  const signalCount = view.getUint32(8, true);
  const sampleCount = view.getUint32(12, true);
  const metaLen = view.getUint32(16, true);
  // bytes 20..23 reserved

  const metaEnd = GCKW_FIXED_HEADER_BYTES + metaLen;
  if (metaEnd > buffer.byteLength) {
    throw new Error('Invalid GCKW binary payload: truncated metadata block');
  }
  const metaJson = new TextDecoder().decode(new Uint8Array(buffer, GCKW_FIXED_HEADER_BYTES, metaLen));
  const manifest = JSON.parse(metaJson) as {
    signals?: string[];
    originalSampleCount?: number;
  };
  const signals = Array.isArray(manifest.signals) ? manifest.signals : [];
  if (signals.length !== signalCount) {
    throw new Error(`GCKW signal count mismatch: header=${signalCount}, manifest=${signals.length}`);
  }

  const padding = (8 - (metaEnd % 8)) % 8;
  const payloadOffset = metaEnd + padding;
  const bytesPerSample = isF64 ? 8 : 4;
  const columnBytes = sampleCount * bytesPerSample;
  const expectedTotal = payloadOffset + signalCount * columnBytes;
  if (expectedTotal > buffer.byteLength) {
    throw new Error(
      `Invalid GCKW binary payload: expected ${expectedTotal} bytes, received ${buffer.byteLength}`,
    );
  }

  const data: Record<string, Float32Array | Float64Array> = {};
  for (let i = 0; i < signalCount; i++) {
    const colOffset = payloadOffset + i * columnBytes;
    const name = signals[i]!;
    if (HOST_IS_LITTLE_ENDIAN) {
      data[name] = isF64
        ? new Float64Array(buffer, colOffset, sampleCount)
        : new Float32Array(buffer, colOffset, sampleCount);
    } else if (isF64) {
      const out = new Float64Array(sampleCount);
      for (let j = 0; j < sampleCount; j++) {
        out[j] = view.getFloat64(colOffset + j * 8, true);
      }
      data[name] = out;
    } else {
      const out = new Float32Array(sampleCount);
      for (let j = 0; j < sampleCount; j++) {
        out[j] = view.getFloat32(colOffset + j * 4, true);
      }
      data[name] = out;
    }
  }

  return {
    signals,
    sampleCount,
    originalSampleCount:
      typeof manifest.originalSampleCount === 'number' ? manifest.originalSampleCount : sampleCount,
    decimated,
    precision,
    data,
  };
}

/**
 * Retrieves calculated signal waveforms in compact GCKW v1 little-endian binary format.
 *
 * @param simulationId Simulation run ID
 * @param options Optional signal filter, time window, maxPoints decimation, and precision
 */
export async function getSimulationResultsBinary(
  simulationId: string,
  options?: BinaryWaveformOptions,
): Promise<BinaryWaveformResult> {
  const params = new URLSearchParams();
  if (options?.signals && options.signals.length > 0) {
    params.set('signals', options.signals.join(','));
  }
  if (options?.tStart !== undefined) {
    params.set('tStart', String(options.tStart));
  }
  if (options?.tEnd !== undefined) {
    params.set('tEnd', String(options.tEnd));
  }
  if (options?.maxPoints !== undefined) {
    params.set('maxPoints', String(options.maxPoints));
  }
  if (options?.precision) {
    params.set('precision', options.precision);
  }
  const qs = params.toString();
  const path = `/simulations/${simulationId}/results/binary${qs ? `?${qs}` : ''}`;
  let response: Response;
  try {
    response = await fetch(apiBase() + path, {
      headers: { Accept: 'application/octet-stream' },
    });
  } catch (err) {
    if (err instanceof TypeError) {
      const origin = backendOrigin() || 'this host';
      throw new ApiError(
        `${ENGINE_UNREACHABLE_PREFIX} at ${origin} (${err.message}). ` +
          'The backend is not running or the connection was lost — start/restart the engine and try again. ' +
          'Your circuit itself was not found to be faulty.',
        0,
        path,
      );
    }
    throw err;
  }
  if (!response.ok) {
    throw new ApiError(await errorMessage(response), response.status, path);
  }
  const buffer = await response.arrayBuffer();
  return decodeBinaryWaveforms(buffer);
}

/**
 * Cancels an in-progress simulation run on the server.
 *
 * @param simulationId Simulation run ID
 */
export function cancelSimulation(simulationId: string): Promise<void> {
  return request(`/simulations/${simulationId}`, { method: 'DELETE' });
}

/**
 * Temporarily pauses an active simulation run.
 *
 * @param simulationId Simulation run ID
 */
export function pauseSimulation(simulationId: string): Promise<SimulationResponse> {
  return request(`/simulations/${simulationId}/pause`, { method: 'POST' });
}

/**
 * Resumes execution of a paused simulation run.
 *
 * @param simulationId Simulation run ID
 */
export function resumeSimulation(simulationId: string): Promise<SimulationResponse> {
  return request(`/simulations/${simulationId}/resume`, { method: 'POST' });
}

/**
 * Continues a completed or timed-out simulation from its retained state.
 * Omit additionalTime on TIMED_OUT runs to resume the remaining time to targetTime.
 */
export function continueSimulation(
  simulationId: string,
  additionalTime?: number,
  timeoutSeconds?: number,
  breakpoints?: Record<string, number[]>,
): Promise<SimulationResponse> {
  const hasBreakpoints = breakpoints && Object.keys(breakpoints).length > 0;
  return request(`/simulations/${simulationId}/continue`, {
    method: 'POST',
    body: JSON.stringify({
      ...(additionalTime !== undefined ? { additionalTime } : {}),
      ...(timeoutSeconds !== undefined ? { timeoutSeconds } : {}),
      ...(hasBreakpoints ? { breakpoints } : {}),
    }),
  });
}

// ========== Script Debug Endpoints ==========

/** Immutable snapshot of one script block's state (breakpoint pause or watch). */
export interface ScriptDebugSnapshot {
  /** Script block (component) name. */
  blockName: string;
  /** 1-based paused source line, -1 when not paused at a statement. */
  line: number;
  /** Simulation time in seconds. */
  time: number;
  /** Time step width in seconds. */
  dt: number;
  /** User (persistent state) variables. */
  variables: Record<string, number>;
  /** Input signal values u1..uN. */
  inputs: number[];
  /** Output signal values y1..yN. */
  outputs: number[];
}

/** Full script debug state of a simulation run. */
export interface ScriptDebugState {
  simulationId: string;
  /** True while the run is paused at a script breakpoint. */
  paused: boolean;
  /** Snapshot of the breakpoint pause, present only while paused. */
  pausedAt?: ScriptDebugSnapshot | null;
  /** Live watch snapshot of every script block. */
  blocks: ScriptDebugSnapshot[];
}

/** Breakpoint map: script block name to 1-based breakpoint source lines. */
export type ScriptBreakpointPatch = Record<string, number[]>;

/**
 * Replaces the script breakpoints of a running simulation's debug session.
 *
 * @param simulationId Simulation run ID
 * @param breakpoints Block name to breakpoint source lines
 */
export function setScriptBreakpoints(
  simulationId: string,
  breakpoints: ScriptBreakpointPatch,
): Promise<void> {
  return request(`/simulations/${simulationId}/debug/breakpoints`, {
    method: 'POST',
    body: JSON.stringify(breakpoints),
  });
}

/**
 * Releases a simulation paused at a script breakpoint, running to the next
 * breakpoint or the end of the run.
 *
 * @param simulationId Simulation run ID
 */
export function debugResume(simulationId: string): Promise<void> {
  return request(`/simulations/${simulationId}/debug/resume`, { method: 'POST' });
}

/**
 * Steps a simulation paused at a script breakpoint by exactly one statement
 * of the paused block, then pauses again.
 *
 * @param simulationId Simulation run ID
 */
export function debugStep(simulationId: string): Promise<void> {
  return request(`/simulations/${simulationId}/debug/step`, { method: 'POST' });
}

/**
 * Gets the script debug state: paused-at-breakpoint snapshot plus a live
 * watch snapshot of every script block.
 *
 * @param simulationId Simulation run ID
 */
export function getScriptDebugState(simulationId: string): Promise<ScriptDebugState> {
  return request(`/simulations/${simulationId}/debug/state`);
}

export interface SimulationStreamHandlers {
  onProgress?: (progress: number, currentTime: number, endTime: number) => void;
  onComplete?: () => void;
  onSimError?: (message: string) => void;
  /** Called when the SSE connection itself fails (simulation outcome unknown). */
  onConnectionError?: () => void;
  /** Called when the run pauses at a script breakpoint. */
  onDebugPaused?: (snapshot: ScriptDebugSnapshot) => void;
}

/**
 * Subscribes to the server's Server-Sent Events (SSE) progress stream for an active simulation.
 *
 * @param simulationId Simulation run ID
 * @param handlers Callback handlers for progress, completion, and error events
 * @returns Disposer function to cleanly terminate the SSE stream
 */
export function streamSimulationProgress(
  simulationId: string,
  handlers: SimulationStreamHandlers,
): () => void {
  const source = new EventSource(`${apiBase()}/simulations/${simulationId}/stream`);
  let done = false;
  const finish = () => {
    if (!done) {
      done = true;
      source.close();
    }
  };

  source.addEventListener('progress', (event) => {
    try {
      const data = JSON.parse((event as MessageEvent).data);
      handlers.onProgress?.(
        data.progress ?? 0,
        data.currentTime ?? 0,
        data.endTime ?? 0,
      );
    } catch {
      // ignore malformed payloads
    }
  });

  source.addEventListener('debug', (event) => {
    try {
      const snapshot = JSON.parse((event as MessageEvent).data) as ScriptDebugSnapshot;
      handlers.onDebugPaused?.(snapshot);
    } catch {
      // ignore malformed payloads
    }
  });

  source.addEventListener('complete', () => {
    finish();
    handlers.onComplete?.();
  });

  source.addEventListener('status', (event) => {
    try {
      const data = JSON.parse((event as MessageEvent).data) as {
        status?: string;
        errorMessage?: string;
      };
      if (data.status === 'COMPLETED' || data.status === 'TIMED_OUT') {
        finish();
        handlers.onComplete?.();
      } else if (data.status === 'FAILED') {
        finish();
        handlers.onSimError?.(data.errorMessage || 'Simulation failed');
      }
    } catch {
      // ignore malformed payloads
    }
  });

  source.addEventListener('error', (event) => {
    if (done) return;
    if (event instanceof MessageEvent && typeof event.data === 'string' && event.data) {
      finish();
      let message = event.data;
      try {
        message = JSON.parse(event.data).errorMessage || message;
      } catch {
        // keep raw payload
      }
      handlers.onSimError?.(message);
    } else {
      finish();
      handlers.onConnectionError?.();
    }
  });

  return finish;
}

/**
 * Converts a byte array to Base64 encoded string using chunked processing.
 */
export function toBase64(bytes: Uint8Array): string {
  let binary = '';
  const chunk = BASE64_CHUNK_SIZE;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunk));
  }
  return btoa(binary);
}

/**
 * Reads a File object as a Base64-encoded string.
 */
export async function fileToBase64(file: File): Promise<string> {
  return toBase64(new Uint8Array(await file.arrayBuffer()));
}

/**
 * Minimal STOMP-over-WebSocket subscription to `/topic/circuits/{id}`.
 * Auto-reconnects with exponential backoff on disconnect.
 *
 * @param circuitId Active circuit ID
 * @param onMessage Message callback invoked on receiving incoming ChangeMessage
 * @param onStatus Connection status change callback
 * @returns Disposer function to cleanly disconnect and cancel reconnect attempts
 */
export function subscribeCircuitChanges(
  circuitId: string,
  onMessage: (msg: ChangeMessage) => void,
  onStatus?: (connected: boolean) => void,
): () => void {
  let socket: WebSocket | null = null;
  let disposed = false;
  let attempt = 0;

  const connect = () => {
    if (disposed) return;
    socket = new WebSocket(wsOrigin() + '/gecko/ws-raw');

    socket.onopen = () => {
      attempt = 0;
      socket!.send(encodeFrame('CONNECT', 'accept-version:1.2\nhost:gecko-editor'));
      socket!.send(
        encodeFrame('SUBSCRIBE', `id:sub-0\ndestination:/topic/circuits/${circuitId}`),
      );
      onStatus?.(true);
    };

    socket.onmessage = (event) => {
      for (const frame of decodeFrames(event.data as string)) {
        if (frame.command === 'MESSAGE' && frame.body) {
          try {
            onMessage(JSON.parse(frame.body));
          } catch {
            // ALLOWED: malformed STOMP frames are ignored without breaking the subscription
          }
        }
      }
    };

    socket.onclose = () => {
      onStatus?.(false);
      if (!disposed) {
        attempt += 1;
        const delay = Math.min(
          INITIAL_WS_RECONNECT_DELAY_MS * 2 ** Math.min(attempt, 4),
          MAX_WS_RECONNECT_DELAY_MS,
        );
        setTimeout(connect, delay);
      }
    };

    socket.onerror = () => socket?.close();
  };

  connect();
  return () => {
    disposed = true;
    socket?.close();
  };
}

/**
 * Computes WebSocket connection URL, honoring injected desktop origin or browser location.
 */
function wsOrigin(): string {
  const base = backendOrigin();
  if (base) {
    return base.replace(/^http/, 'ws');
  }
  const proto = location.protocol === 'https:' ? 'wss' : 'ws';
  return `${proto}://${location.host}`;
}

function encodeFrame(command: string, headers: string, body = ''): string {
  return `${command}\n${headers}\n\n${body}\0`;
}

interface StompFrame {
  command: string;
  body?: string;
}

function decodeFrames(data: string): StompFrame[] {
  return data
    .split('\0')
    .filter((frame) => frame.trim().length > 0)
    .map((frame) => {
      const [head, ...rest] = frame.split('\n\n');
      const [command] = head.split('\n');
      return { command: command.trim(), body: rest.join('\n\n') };
    });
}

// ========== Examples Endpoints ==========

export interface ExampleDto {
  id: string;
  name: string;
  category: string;
  description: string;
  filename?: string;
  content?: string;
  custom?: boolean;
}

/**
 * Retrieves raw decompressed .ipes content of an active circuit.
 */
export function getRawCircuit(circuitId: string): Promise<string> {
  return request(`/circuits/${circuitId}/raw`);
}

/**
 * Fetches all circuit examples available on disk via backend REST API.
 */
export function listExamplesApi(): Promise<ExampleDto[]> {
  return request('/examples');
}

/**
 * Creates and registers a new example in the examples directory.
 */
export function createExampleApi(data: {
  id?: string;
  name: string;
  category: string;
  description: string;
  content: string;
  overwrite?: boolean;
}): Promise<ExampleDto> {
  return request('/examples', {
    method: 'POST',
    body: JSON.stringify(data),
  });
}

/**
 * Updates metadata and/or content of an existing circuit example on disk.
 */
export function updateExampleApi(
  id: string,
  data: {
    name?: string;
    category?: string;
    description?: string;
    content?: string;
  },
): Promise<ExampleDto> {
  return request(`/examples/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: JSON.stringify(data),
  });
}

/**
 * Deletes a circuit example file and unregisters it from manifest.json.
 */
export function deleteExampleApi(id: string): Promise<void> {
  return request(`/examples/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  });
}

