// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as client from '../src/api/client';

const fetchMock = vi.fn();
vi.stubGlobal('fetch', fetchMock);

afterEach(() => {
  fetchMock.mockReset();
});

function jsonResponse(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: new Headers({ 'content-type': 'application/json' }),
    json: () => Promise.resolve(body),
    text: () => Promise.resolve(JSON.stringify(body)),
  } as unknown as Response;
}

describe('api client', () => {
  it('getCatalog hits the right URL', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ types: [{ type: 1, name: 'LK_R', family: 'LK' }] }));
    const result = await client.getCatalog();
    expect(fetchMock.mock.calls[0][0]).toBe('/gecko/api/v1/circuits/catalog');
    expect(result.types[0].name).toBe('LK_R');
  });

  it('getEditorModel fetches the snapshot', async () => {
    fetchMock.mockResolvedValue(
      jsonResponse({ circuitId: 'c1', modelVersion: 3, components: [], connections: [] }),
    );
    const snapshot = await client.getEditorModel('c1');
    expect(fetchMock.mock.calls[0][0]).toBe('/gecko/api/v1/circuits/c1/model');
    expect(snapshot.modelVersion).toBe(3);
  });

  it('createComponent posts the body and returns the change message', async () => {
    const change = { circuitId: 'c1', modelVersion: 1, operation: 'createComponent', payload: {} };
    fetchMock.mockResolvedValue(jsonResponse(change, 201));
    const result = await client.createComponent('c1', {
      family: 'LK',
      type: 1,
      x: 10,
      y: 20,
      orientation: 503,
    });
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe('/gecko/api/v1/circuits/c1/components');
    expect(init.method).toBe('POST');
    expect(JSON.parse(init.body)).toEqual({ family: 'LK', type: 1, x: 10, y: 20, orientation: 503 });
    expect(result.operation).toBe('createComponent');
  });

  it('patchComponent URL-encodes the component name', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ circuitId: 'c1', modelVersion: 2, operation: 'patchComponent' }));
    await client.patchComponent('c1', 'R load', { x: 5 });
    const [url] = fetchMock.mock.calls[0];
    expect(url).toBe('/gecko/api/v1/circuits/c1/components/R%20load');
  });

  it('deleteConnection uses the index path', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ circuitId: 'c1', modelVersion: 4, operation: 'deleteConnection' }));
    await client.deleteConnection('c1', 7);
    expect(fetchMock.mock.calls[0][0]).toBe('/gecko/api/v1/circuits/c1/connections/7');
    expect(fetchMock.mock.calls[0][1].method).toBe('DELETE');
  });

  it('patchConnection sends label changes for wire net labels', async () => {
    fetchMock.mockResolvedValue(
      jsonResponse({ circuitId: 'c1', modelVersion: 9, operation: 'patchConnection', payload: { index: 3, label: 'GND', points: [] } }),
    );
    await client.patchConnection('c1', 3, { label: 'GND' });
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe('/gecko/api/v1/circuits/c1/connections/3');
    expect(init.method).toBe('PATCH');
    expect(JSON.parse(init.body)).toEqual({ label: 'GND' });
  });

  it('setNodeLabel puts terminalIndex, side and label', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ circuitId: 'c1', modelVersion: 5, operation: 'setNodeLabel' }));
    await client.setNodeLabel('c1', 'R1', 0, 'y', 'gnd');
    const [, init] = fetchMock.mock.calls[0];
    expect(init.method).toBe('PUT');
    expect(JSON.parse(init.body)).toEqual({ terminalIndex: 0, side: 'y', label: 'gnd' });
  });

  it('undo posts without a body', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ circuitId: 'c1', modelVersion: 6, operation: 'undo' }));
    await client.undo('c1');
    expect(fetchMock.mock.calls[0][0]).toBe('/gecko/api/v1/circuits/c1/undo');
    expect(fetchMock.mock.calls[0][1].method).toBe('POST');
  });

  it('surfaces the server detail message on errors', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ detail: 'Circuit not found: nope' }, 404));
    await expect(client.getEditorModel('nope')).rejects.toThrow('Circuit not found: nope');
  });

  it('surfaces RFC-7807 problem+json detail and errorCode and falls back to message', async () => {
    fetchMock.mockResolvedValueOnce({
      ok: false,
      status: 400,
      headers: new Headers({ 'content-type': 'application/problem+json' }),
      json: () =>
        Promise.resolve({
          type: 'https://geckocircuits.org/problems/validation-failed',
          title: 'Validation Failed',
          status: 400,
          detail: 'Invalid request parameters',
          errorCode: 'VALIDATION_FAILED',
        }),
    } as unknown as Response);
    await expect(client.getEditorModel('bad')).rejects.toThrow(
      'Invalid request parameters [VALIDATION_FAILED]',
    );

    fetchMock.mockResolvedValueOnce(
      jsonResponse({ detail: '', message: 'Fallback legacy error' }, 500),
    );
    await expect(client.getEditorModel('err')).rejects.toThrow('Fallback legacy error');
  });

  it('falls back to the HTTP status when the body is not JSON', async () => {
    fetchMock.mockResolvedValue({
      ok: false,
      status: 502,
      headers: new Headers(),
      json: () => Promise.reject(new Error('no json')),
    } as unknown as Response);
    await expect(client.undo('c1')).rejects.toThrow('HTTP 502');
  });

  it('uploadIpes resolves the circuitId from the load response', async () => {
    fetchMock.mockResolvedValue(
      jsonResponse({ circuitId: 'abc', status: 'loaded', filename: 'x.ipes', componentCount: 3 }, 201),
    );
    const id = await client.uploadIpes(new File(['fake'], 'x.ipes'));
    expect(id).toBe('abc');
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe('/gecko/api/v1/circuits/parse');
    expect(JSON.parse(init.body).filename).toBe('x.ipes');
    expect(JSON.parse(init.body).content.length).toBeGreaterThan(0);
  });

  it('uploadIpes rejects when the server reports a parse failure', async () => {
    fetchMock.mockResolvedValue(
      jsonResponse({ status: 'failed', filename: 'x.ipes', errorMessage: 'bad gzip' }, 400),
    );
    await expect(client.uploadIpes(new File(['x'], 'x.ipes'))).rejects.toThrow();
  });
});

describe('downloadIpes', () => {
  afterEach(() => {
    delete (globalThis as { __TAURI__?: unknown }).__TAURI__;
  });

  function blobResponse(): Response {
    return {
      ok: true,
      status: 200,
      blob: () => Promise.resolve(new Blob([new Uint8Array([1, 2, 3])])),
    } as unknown as Response;
  }

  it('uses the browser anchor download without __TAURI__ (jsdom)', async () => {
    URL.createObjectURL = vi.fn().mockReturnValue('blob:x');
    URL.revokeObjectURL = vi.fn();
    const clicks: string[] = [];
    const originalCreate = document.createElement.bind(document);
    vi.spyOn(document, 'createElement').mockImplementation((tag: string) => {
      const el = originalCreate(tag);
      if (tag === 'a') {
        const anchor = el as HTMLAnchorElement;
        anchor.click = () => clicks.push(anchor.download);
      }
      return el;
    });
    fetchMock.mockResolvedValue(blobResponse());
    await client.downloadIpes('c1', 'circ');
    expect(fetchMock.mock.calls[0][0]).toBe('/gecko/api/v1/circuits/c1/ipes');
    expect(clicks).toEqual(['circ.ipes']);
    vi.restoreAllMocks();
  });

  it('routes through the native save dialog on the desktop', async () => {
    const invoke = vi.fn().mockResolvedValue('C:/x/chosen.ipes');
    (globalThis as { __TAURI__?: unknown }).__TAURI__ = {
      core: { invoke: invoke as never },
    };
    fetchMock.mockResolvedValue(blobResponse());
    await client.downloadIpes('c1', 'circ.ipes');
    expect(invoke).toHaveBeenCalledWith('save_file_dialog', {
      base64: expect.any(String),
      suggestedName: 'circ.ipes',
    });
    expect(invoke.mock.calls[0][1].base64.length).toBeGreaterThan(0);
  });
});

describe('api client with injected backend origin', () => {
  beforeEach(() => {
    // API base is computed at module load; force re-evaluation per test
    vi.resetModules();
  });

  afterEach(() => {
    delete (globalThis as { __GECKO_BACKEND__?: string }).__GECKO_BACKEND__;
    vi.resetModules();
  });

  it('prefixes API calls with the injected origin', async () => {
    (globalThis as { __GECKO_BACKEND__?: string }).__GECKO_BACKEND__ = 'http://127.0.0.1:54321';
    const injected = await import('../src/api/client');
    fetchMock.mockResolvedValue(jsonResponse({ types: [] }));
    await injected.getCatalog();
    expect(fetchMock.mock.calls[0][0]).toBe('http://127.0.0.1:54321/gecko/api/v1/circuits/catalog');
  });

  it('keeps relative URLs when no origin is injected', async () => {
    const injected = await import('../src/api/client');
    fetchMock.mockResolvedValue(jsonResponse({ types: [] }));
    await injected.getCatalog();
    expect(fetchMock.mock.calls[0][0]).toBe('/gecko/api/v1/circuits/catalog');
  });

  it('derives the WS origin from the injected backend origin', async () => {
    (globalThis as { __GECKO_BACKEND__?: string }).__GECKO_BACKEND__ = 'https://127.0.0.1:54321';
    const injected = await import('../src/api/client');
    const urls: string[] = [];
    class FakeWebSocket {
      constructor(url: string) {
        urls.push(url);
      }
      onopen: (() => void) | null = null;
      onmessage: ((event: unknown) => void) | null = null;
      onclose: (() => void) | null = null;
      onerror: (() => void) | null = null;
      send() {}
      close() {}
    }
    vi.stubGlobal('WebSocket', FakeWebSocket);
    const dispose = injected.subscribeCircuitChanges('c1', () => {});
    dispose();
    expect(urls[0]).toBe('wss://127.0.0.1:54321/gecko/ws-raw');
  });

  it('throws ApiError with HTTP status code and endpoint path on failures', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ detail: 'Simulation failed to initialize' }, 400));
    try {
      await client.getSimulation('sim-bad');
      expect.unreachable('Should have thrown ApiError');
    } catch (err) {
      expect(err).toBeInstanceOf(client.ApiError);
      const apiErr = err as client.ApiError;
      expect(apiErr.status).toBe(400);
      expect(apiErr.endpoint).toBe('/simulations/sim-bad');
      expect(apiErr.message).toBe('Simulation failed to initialize');
    }
  });

  it('supports pause, resume, and cancel simulation lifecycle endpoints', async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse({ simulationId: 's1', status: 'PAUSED' }));
    const paused = await client.pauseSimulation('s1');
    expect(paused.status).toBe('PAUSED');
    expect(fetchMock.mock.calls[0][0]).toContain('/simulations/s1/pause');

    fetchMock.mockResolvedValueOnce(jsonResponse({ simulationId: 's1', status: 'RUNNING' }));
    const resumed = await client.resumeSimulation('s1');
    expect(resumed.status).toBe('RUNNING');
    expect(fetchMock.mock.calls[1][0]).toContain('/simulations/s1/resume');

    fetchMock.mockResolvedValueOnce(jsonResponse({}));
    await client.cancelSimulation('s1');
    expect(fetchMock.mock.calls[2][0]).toContain('/simulations/s1');
    expect(fetchMock.mock.calls[2][1].method).toBe('DELETE');
  });

  it('appends includeResults=false query param on slim getSimulation requests', async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse({ simulationId: 's1', status: 'RUNNING' }));
    await client.getSimulation('s1', { includeResults: false });
    expect(fetchMock.mock.calls[0][0]).toBe('/gecko/api/v1/simulations/s1?includeResults=false');

    fetchMock.mockResolvedValueOnce(jsonResponse({ simulationId: 's1', status: 'COMPLETED', results: {} }));
    await client.getSimulation('s1');
    expect(fetchMock.mock.calls[1][0]).toBe('/gecko/api/v1/simulations/s1');
  });

  it('decodes GCKW v1 binary waveforms (f32 and f64) and validates header integrity', async () => {
    function buildGckw(
      signals: string[],
      columns: number[][],
      precision: 'f32' | 'f64',
      decimated: boolean,
    ): ArrayBuffer {
      const sampleCount = columns[0]?.length ?? 0;
      const meta = JSON.stringify({
        signals,
        sampleCount,
        originalSampleCount: decimated ? sampleCount * 2 : sampleCount,
        decimated,
        precision,
      });
      const metaBytes = new TextEncoder().encode(meta);
      const unpadded = 24 + metaBytes.length;
      const pad = (8 - (unpadded % 8)) % 8;
      const payloadOffset = unpadded + pad;
      const bps = precision === 'f64' ? 8 : 4;
      const buf = new ArrayBuffer(payloadOffset + signals.length * sampleCount * bps);
      const view = new DataView(buf);
      view.setUint8(0, 'G'.charCodeAt(0));
      view.setUint8(1, 'C'.charCodeAt(0));
      view.setUint8(2, 'K'.charCodeAt(0));
      view.setUint8(3, 'W'.charCodeAt(0));
      view.setUint16(4, 1, true);
      view.setUint8(6, precision === 'f64' ? 1 : 0);
      view.setUint8(7, decimated ? 1 : 0);
      view.setUint32(8, signals.length, true);
      view.setUint32(12, sampleCount, true);
      view.setUint32(16, metaBytes.length, true);
      view.setUint32(20, 0, true);
      new Uint8Array(buf, 24, metaBytes.length).set(metaBytes);
      let off = payloadOffset;
      for (const col of columns) {
        for (const v of col) {
          if (precision === 'f64') {
            view.setFloat64(off, v, true);
            off += 8;
          } else {
            view.setFloat32(off, v, true);
            off += 4;
          }
        }
      }
      return buf;
    }

    const f32Buf = buildGckw(['time', 'V_out'], [[0, 0.5, 1.0], [10, 12.5, 15]], 'f32', true);
    fetchMock.mockResolvedValueOnce({
      ok: true,
      status: 200,
      headers: new Headers({ 'content-type': 'application/octet-stream' }),
      arrayBuffer: () => Promise.resolve(f32Buf),
    } as unknown as Response);

    const decoded = await client.getSimulationResultsBinary('sim-bin', {
      signals: ['time', 'V_out'],
      tStart: 0,
      tEnd: 1,
      maxPoints: 3,
      precision: 'f32',
    });
    expect(fetchMock.mock.calls[0][0]).toBe(
      '/gecko/api/v1/simulations/sim-bin/results/binary?signals=time%2CV_out&tStart=0&tEnd=1&maxPoints=3&precision=f32',
    );
    expect(decoded.precision).toBe('f32');
    expect(decoded.decimated).toBe(true);
    expect(decoded.originalSampleCount).toBe(6);
    expect(decoded.data['time']).toBeInstanceOf(Float32Array);
    expect(Array.from(decoded.data['V_out']!)).toEqual([10, 12.5, 15]);

    const f64Buf = buildGckw(['V_out'], [[1.1234567890123, 2.5]], 'f64', false);
    const decoded64 = client.decodeBinaryWaveforms(f64Buf);
    expect(decoded64.precision).toBe('f64');
    expect(decoded64.data['V_out']).toBeInstanceOf(Float64Array);
    expect(decoded64.data['V_out']![0]).toBeCloseTo(1.1234567890123, 12);

    expect(() => client.decodeBinaryWaveforms(new ArrayBuffer(8))).toThrow(/truncated header/);
    const badMagic = new Uint8Array(24);
    expect(() => client.decodeBinaryWaveforms(badMagic.buffer)).toThrow(/unexpected magic/);
  });

  it('handles network TypeError, invalid JSON SyntaxError, text responses, and fallback error parsing', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'));
    await expect(client.getCatalog()).rejects.toThrow(client.ENGINE_UNREACHABLE_PREFIX);

    fetchMock.mockResolvedValueOnce({
      ok: true,
      status: 200,
      headers: new Headers({ 'content-type': 'application/json' }),
      json: () => Promise.reject(new SyntaxError('Unexpected end of JSON')),
    } as unknown as Response);
    await expect(client.getSimulationResults('sim-trunc')).rejects.toThrow(/Invalid or truncated JSON/);

    fetchMock.mockResolvedValueOnce({
      ok: true,
      status: 200,
      headers: new Headers({ 'content-type': 'text/plain' }),
      text: () => Promise.resolve('RAW_IPES_TEXT'),
    } as unknown as Response);
    expect(await client.getRawCircuit('c1')).toBe('RAW_IPES_TEXT');

    fetchMock.mockResolvedValueOnce({
      ok: false,
      status: 503,
      headers: new Headers({ 'content-type': 'application/json' }),
      json: () => Promise.reject(new Error('not json')),
    } as unknown as Response);
    await expect(client.getCatalog()).rejects.toThrow('HTTP 503');
  });

  it('covers script debug endpoints, examples endpoints, native library upload, and engine version', async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse({ version: '3.2.0' }));
    expect(await client.getEngineVersion()).toBe('3.2.0');

    fetchMock.mockResolvedValueOnce(jsonResponse({ version: '   ' }));
    expect(await client.getEngineVersion()).toBeNull();

    fetchMock.mockRejectedValueOnce(new Error('offline'));
    expect(await client.getEngineVersion()).toBeNull();

    fetchMock.mockResolvedValueOnce(jsonResponse({}));
    await client.setScriptBreakpoints('sim-1', { 'SCRIPT.1': [2, 5] });
    expect(fetchMock.mock.calls[3][0]).toContain('/simulations/sim-1/debug/breakpoints');

    fetchMock.mockResolvedValueOnce(jsonResponse({}));
    await client.debugResume('sim-1');
    fetchMock.mockResolvedValueOnce(jsonResponse({}));
    await client.debugStep('sim-1');
    fetchMock.mockResolvedValueOnce(jsonResponse({ simulationId: 'sim-1', paused: true, blocks: [] }));
    const dbgState = await client.getScriptDebugState('sim-1');
    expect(dbgState.paused).toBe(true);

    fetchMock.mockResolvedValueOnce(jsonResponse({ status: 'ok', circuitId: 'c1', filename: 'ctrl.dll' }));
    await client.uploadNativeLibrary('c1', 'ctrl.dll', 'AQID');
    expect(fetchMock.mock.calls.some(([url]) => String(url).includes('/native-library'))).toBe(true);

    fetchMock.mockResolvedValueOnce(jsonResponse([{ id: 'buck', name: 'Buck', category: 'Power', description: '' }]));
    expect(await client.listExamplesApi()).toHaveLength(1);
    fetchMock.mockResolvedValueOnce(jsonResponse({ id: 'ex1', name: 'Ex1', category: 'Power', description: '' }));
    await client.createExampleApi({ name: 'Ex1', category: 'Power', description: 'd', content: 'x' });
    fetchMock.mockResolvedValueOnce(jsonResponse({ id: 'ex1', name: 'Ex2', category: 'Power', description: '' }));
    await client.updateExampleApi('ex1', { name: 'Ex2' });
    fetchMock.mockResolvedValueOnce(jsonResponse({}));
    await client.deleteExampleApi('ex1');
  });

  it('streams SSE simulation events (progress, debug, complete, error) and handles STOMP frames', () => {
    const listeners = new Map<string, ((ev: unknown) => void)[]>();
    const closeSpy = vi.fn();
    class FakeEventSource {
      constructor(public url: string) {}
      addEventListener(type: string, cb: (ev: unknown) => void) {
        const list = listeners.get(type) ?? [];
        list.push(cb);
        listeners.set(type, list);
      }
      close() {
        closeSpy();
      }
    }
    vi.stubGlobal('EventSource', FakeEventSource);

    const onProgress = vi.fn();
    const onDebugPaused = vi.fn();
    const onComplete = vi.fn();
    const onSimError = vi.fn();
    const onConnectionError = vi.fn();

    const stop = client.streamSimulationProgress('s1', {
      onProgress,
      onDebugPaused,
      onComplete,
      onSimError,
      onConnectionError,
    });

    listeners.get('progress')?.forEach((cb) =>
      cb({ data: JSON.stringify({ progress: 0.4, currentTime: 1e-3, endTime: 2e-3 }) }),
    );
    expect(onProgress).toHaveBeenCalledWith(0.4, 1e-3, 2e-3);

    listeners.get('debug')?.forEach((cb) =>
      cb({ data: JSON.stringify({ blockName: 'SCRIPT.1', line: 3, time: 0, dt: 1e-6, variables: {}, inputs: [], outputs: [] }) }),
    );
    expect(onDebugPaused).toHaveBeenCalledWith(expect.objectContaining({ blockName: 'SCRIPT.1', line: 3 }));

    listeners.get('complete')?.forEach((cb) => cb({}));
    expect(onComplete).toHaveBeenCalledTimes(1);
    expect(closeSpy).toHaveBeenCalledTimes(1);
    stop();

    // Test SSE error branches (MessageEvent vs connection error)
    listeners.clear();
    client.streamSimulationProgress('s2', { onSimError, onConnectionError });
    listeners.get('error')?.forEach((cb) =>
      cb(new MessageEvent('error', { data: JSON.stringify({ errorMessage: 'Matrix singular' }) })),
    );
    expect(onSimError).toHaveBeenCalledWith('Matrix singular');

    listeners.clear();
    client.streamSimulationProgress('s3', { onSimError, onConnectionError });
    listeners.get('error')?.forEach((cb) => cb(new Event('error')));
    expect(onConnectionError).toHaveBeenCalledTimes(1);

    // STOMP WebSocket frame decode & status callbacks
    const sent: string[] = [];
    const activeSocket: {
      onopen: (() => void) | null;
      onmessage: ((e: { data: string }) => void) | null;
      onclose: (() => void) | null;
      onerror: (() => void) | null;
      send: (msg: string) => void;
      close: () => void;
    } = {
      onopen: null,
      onmessage: null,
      onclose: null,
      onerror: null,
      send: (msg: string) => sent.push(msg),
      close: vi.fn(),
    };
    vi.stubGlobal(
      'WebSocket',
      vi.fn(function () {
        return activeSocket;
      }),
    );
    const onMsg = vi.fn();
    const onStatus = vi.fn();
    const dispose = client.subscribeCircuitChanges('c1', onMsg, onStatus);
    activeSocket.onopen?.();
    expect(onStatus).toHaveBeenCalledWith(true);
    expect(sent.length).toBe(2);

    activeSocket.onmessage?.({
      data: 'MESSAGE\ndestination:/topic/circuits/c1\n\n{"circuitId":"c1","modelVersion":9}\0MESSAGE\n\n{bad-json\0',
    });
    expect(onMsg).toHaveBeenCalledWith({ circuitId: 'c1', modelVersion: 9 });
    dispose();
    activeSocket.onclose?.();
    expect(onStatus).toHaveBeenCalledWith(false);
  });
});
