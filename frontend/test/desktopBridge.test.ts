import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  canUseNativeLibraryDialog,
  computeRelativePathIfUnderDir,
  getLocalFsAvailableSnapshot,
  hasActiveFileTarget,
  hasDiskDirectoryPath,
  hasDiskFileAccess,
  isDesktop,
  isNativeLibraryDiskPath,
  openFileNative,
  openNativeLibraryNative,
  probeLocalFsBridge,
  readIpesFileNative,
  resetLocalFsCacheForTests,
  resolveNativeLibraryPath,
  resolveSiblingPath,
  saveFileDirectNative,
  saveFileNative,
  subscribeLocalFsAvailability,
} from '../src/desktop';
import { editorReducer, initialState } from '../src/model/store';

type RouteHandler = (url: string, init?: RequestInit) => Response | Promise<Response>;

function mockFetchByPath(routes: Record<string, RouteHandler>) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
    const match = Object.entries(routes).find(([suffix]) => url.endsWith(suffix));
    if (!match) {
      throw new Error(`Unexpected fetch URL: ${url}`);
    }
    return match[1](url, init);
  });
}

function readJsonBody(init?: RequestInit): Record<string, unknown> {
  if (typeof init?.body !== 'string') {
    throw new Error('Expected JSON string request body');
  }
  return JSON.parse(init.body) as Record<string, unknown>;
}

describe('Desktop Tauri bridge & filePath handling', () => {
  const scope = globalThis as {
    __TAURI__?: unknown;
    __TAURI_INTERNALS__?: unknown;
  };

  afterEach(() => {
    delete scope.__TAURI__;
    delete scope.__TAURI_INTERNALS__;
    delete (scope as { showOpenFilePicker?: unknown }).showOpenFilePicker;
    delete (scope as { showSaveFilePicker?: unknown }).showSaveFilePicker;
    resetLocalFsCacheForTests();
    vi.restoreAllMocks();
  });

  it('detects Tauri desktop mode via either __TAURI__.core or __TAURI_INTERNALS__', () => {
    expect(isDesktop()).toBe(false);

    scope.__TAURI_INTERNALS__ = { invoke: async () => null };
    expect(isDesktop()).toBe(true);

    delete scope.__TAURI_INTERNALS__;
    scope.__TAURI__ = { core: { invoke: async () => null } };
    expect(isDesktop()).toBe(true);
  });

  it('keeps isNativeLibraryDiskPath as an alias for hasDiskDirectoryPath', () => {
    expect(isNativeLibraryDiskPath).toBe(hasDiskDirectoryPath);
    expect(hasDiskDirectoryPath('C:\\proj\\demo\\circuit.ipes')).toBe(true);
    expect(hasDiskDirectoryPath('/home/user/circuit.ipes')).toBe(true);
    expect(hasDiskDirectoryPath('bare.ipes')).toBe(false);
    expect(hasDiskDirectoryPath(null)).toBe(false);
  });

  it('computes relative library paths when under the circuit directory', () => {
    expect(
      computeRelativePathIfUnderDir(
        'C:\\proj\\demo\\circuit.ipes',
        'C:\\proj\\demo\\ctrl.dll',
      ),
    ).toBe('ctrl.dll');

    expect(
      computeRelativePathIfUnderDir(
        'C:\\proj\\demo\\circuit.ipes',
        'c:\\PROJ\\demo\\build\\ctrl.dll',
      ),
    ).toBe('build/ctrl.dll');

    expect(
      computeRelativePathIfUnderDir(
        '/home/user/proj/circuit.ipes',
        '/home/user/proj/libctrl.so',
      ),
    ).toBe('libctrl.so');

    expect(
      computeRelativePathIfUnderDir(
        'C:\\proj\\demo\\circuit.ipes',
        'D:\\shared\\ctrl.dll',
      ),
    ).toBe('D:\\shared\\ctrl.dll');
  });

  it('resolves sibling paths portably across POSIX and Windows separators', () => {
    expect(
      resolveSiblingPath(
        '/Users/dev/proj/circuit.ipes',
        'generated\\ctrl_mcu_gecko.hpp',
      ),
    ).toBe('/Users/dev/proj/generated/ctrl_mcu_gecko.hpp');

    expect(
      resolveSiblingPath(
        'C:\\proj\\demo\\circuit.ipes',
        'generated/ctrl_mcu_gecko.hpp',
      ),
    ).toBe('C:\\proj\\demo\\generated\\ctrl_mcu_gecko.hpp');

    expect(resolveSiblingPath('/home/dev/proj/circuit.ipes', './sub/ctrl.h')).toBe(
      '/home/dev/proj/sub/ctrl.h',
    );
    expect(resolveSiblingPath('C:\\proj\\demo\\circuit.ipes', '.\\ctrl.h')).toBe(
      'C:\\proj\\demo\\ctrl.h',
    );
    expect(resolveSiblingPath('/circuit.ipes', 'ctrl.h')).toBe('/ctrl.h');
    expect(resolveSiblingPath('circuit.ipes', 'ctrl.h')).toBe('ctrl.h');
  });

  it('resolves persisted NativeC library paths for desktop disk paths and File fallbacks', () => {
    expect(
      resolveNativeLibraryPath(
        'C:\\proj\\demo\\circuit.ipes',
        'C:\\proj\\demo\\build\\ctrl.dll',
        'ctrl.dll',
      ),
    ).toBe('build/ctrl.dll');
    expect(
      resolveNativeLibraryPath(
        'C:\\proj\\demo\\circuit.ipes',
        'D:\\shared\\ctrl.dll',
        'ctrl.dll',
      ),
    ).toBe('D:\\shared\\ctrl.dll');
    expect(resolveNativeLibraryPath('C:\\proj\\demo\\circuit.ipes', undefined, 'ctrl.dll')).toBe(
      'ctrl.dll',
    );
    expect(resolveNativeLibraryPath(null, 'C:\\libs\\ctrl.dll', 'ctrl.dll')).toBe(
      'C:\\libs\\ctrl.dll',
    );
  });

  it('distinguishes native dialog cancellation, missing command, real errors, and picks', async () => {
    expect(await openNativeLibraryNative(null)).toEqual({ status: 'unavailable' });

    const invoke = vi.fn();
    scope.__TAURI__ = { core: { invoke } };

    invoke.mockResolvedValueOnce(null);
    expect(await openNativeLibraryNative(null)).toEqual({ status: 'cancelled' });

    invoke.mockRejectedValueOnce(new Error('Command open_native_library_dialog not found'));
    expect(await openNativeLibraryNative(null)).toEqual({ status: 'unavailable' });

    invoke.mockRejectedValueOnce(new Error('Permission denied reading library'));
    expect(await openNativeLibraryNative(null)).toEqual({
      status: 'error',
      message: 'Permission denied reading library',
    });

    invoke.mockResolvedValueOnce({ name: 'ctrl.dll', base64: 'AQID', path: 'C:\\libs\\ctrl.dll' });
    expect(await openNativeLibraryNative('C:\\proj\\demo\\circuit.ipes')).toEqual({
      status: 'picked',
      payload: { name: 'ctrl.dll', base64: 'AQID', path: 'C:\\libs\\ctrl.dll' },
    });
  });

  it('preserves snap.filePath on SNAPSHOT even when circuitId changes', () => {
    const next = editorReducer(
      { ...initialState, circuitId: 'old-id', filePath: null },
      {
        type: 'SNAPSHOT',
        snapshot: {
          circuitId: 'new-id',
          modelVersion: 1,
          filename: 'circuit.ipes',
          filePath: 'C:\\proj\\demo\\circuit.ipes',
          dpix: 16,
          components: [],
          wires: [],
        },
      },
    );
    expect(next.filePath).toBe('C:\\proj\\demo\\circuit.ipes');

    const cleared = editorReducer(next, {
      type: 'SNAPSHOT',
      snapshot: {
        circuitId: 'another-id',
        modelVersion: 1,
        filename: 'browser.ipes',
        dpix: 16,
        components: [],
        wires: [],
      },
    });
    expect(cleared.filePath).toBeNull();
  });

  it('retries probeLocalFsBridge after network failure or 502/503 and caches settled states', async () => {
    let calls = 0;
    const listener = vi.fn();
    const unsub = subscribeLocalFsAvailability(listener);

    mockFetchByPath({
      '/local-fs/capabilities': () => {
        calls += 1;
        if (calls === 1) throw new TypeError('Failed to fetch');
        if (calls === 2) return new Response('Bad Gateway', { status: 502 });
        if (calls === 3) return new Response('Unavailable', { status: 503 });
        return new Response(JSON.stringify({ available: true }), { status: 200 });
      },
    });

    // Before probe resolves, disk access is gated off and dialog can still be attempted
    expect(hasDiskFileAccess('C:\\proj\\saved.ipes')).toBe(false);
    expect(hasActiveFileTarget('C:\\proj\\saved.ipes')).toBe(false);
    expect(canUseNativeLibraryDialog()).toBe(true);

    expect(await probeLocalFsBridge()).toBe(false);
    expect(canUseNativeLibraryDialog()).toBe(false);
    expect(await probeLocalFsBridge()).toBe(false);
    expect(canUseNativeLibraryDialog()).toBe(false);
    expect(await probeLocalFsBridge()).toBe(false);
    expect(canUseNativeLibraryDialog()).toBe(false);
    expect(listener).toHaveBeenCalledTimes(1);

    expect(await probeLocalFsBridge()).toBe(true);
    expect(calls).toBe(4);
    expect(listener).toHaveBeenCalledTimes(2);
    expect(hasDiskFileAccess('C:\\proj\\saved.ipes')).toBe(true);
    expect(hasActiveFileTarget('C:\\proj\\saved.ipes')).toBe(true);
    expect(canUseNativeLibraryDialog()).toBe(true);

    // Settled result is cached
    expect(await probeLocalFsBridge()).toBe(true);
    expect(calls).toBe(4);
    unsub();
  });

  it('caches explicit available: false and 403/501 responses and disables sync native dialog', async () => {
    let calls = 0;
    mockFetchByPath({
      '/local-fs/capabilities': () => {
        calls += 1;
        return new Response(JSON.stringify({ available: false }), { status: 200 });
      },
    });

    expect(await probeLocalFsBridge()).toBe(false);
    expect(await probeLocalFsBridge()).toBe(false);
    expect(calls).toBe(1);
    expect(canUseNativeLibraryDialog()).toBe(false);
    expect(hasDiskFileAccess('C:\\proj\\saved.ipes')).toBe(false);
    expect(hasActiveFileTarget('C:\\proj\\saved.ipes')).toBe(false);

    resetLocalFsCacheForTests();
    calls = 0;
    vi.restoreAllMocks();
    mockFetchByPath({
      '/local-fs/capabilities': () => {
        calls += 1;
        return new Response('', { status: 403 });
      },
    });

    expect(await probeLocalFsBridge()).toBe(false);
    expect(await probeLocalFsBridge()).toBe(false);
    expect(calls).toBe(1);
    expect(canUseNativeLibraryDialog()).toBe(false);

    resetLocalFsCacheForTests();
    calls = 0;
    vi.restoreAllMocks();
    mockFetchByPath({
      '/local-fs/capabilities': () => {
        calls += 1;
        return new Response('', { status: 501 });
      },
    });

    expect(await probeLocalFsBridge()).toBe(false);
    expect(await probeLocalFsBridge()).toBe(false);
    expect(calls).toBe(1);
    expect(canUseNativeLibraryDialog()).toBe(false);

    // In desktop mode, canUseNativeLibraryDialog is always true
    scope.__TAURI__ = { core: { invoke: async () => null } };
    expect(canUseNativeLibraryDialog()).toBe(true);
  });

  it('uses the localhost /local-fs REST bridge with expected URLs and payloads', async () => {
    let openCircuitCalls = 0;
    let openLibCalls = 0;
    let readIpesCalls = 0;
    const listener = vi.fn();
    const unsub = subscribeLocalFsAvailability(listener);

    const fetchMock = mockFetchByPath({
      '/local-fs/open-circuit': (_url, init) => {
        openCircuitCalls += 1;
        const body = readJsonBody(init);
        if (openCircuitCalls === 1) {
          expect(body).toEqual({ currentPath: 'C:\\prev\\a.ipes' });
          return new Response(
            JSON.stringify({
              status: 'picked',
              name: 'washer.ipes',
              path: 'C:\\proj\\washer.ipes',
              base64: 'QUJD',
            }),
            { status: 200 },
          );
        }
        if (openCircuitCalls === 2) {
          return new Response(JSON.stringify({ status: 'cancelled' }), { status: 200 });
        }
        return new Response('', { status: 501 });
      },
      '/local-fs/open-native-library': (_url, init) => {
        openLibCalls += 1;
        expect(readJsonBody(init)).toEqual({ currentPath: 'C:\\proj\\washer.ipes' });
        if (openLibCalls === 1) {
          return new Response(
            JSON.stringify({
              status: 'picked',
              name: 'ctrl.dll',
              path: 'C:\\proj\\ctrl.dll',
              base64: 'TVo=',
            }),
            { status: 200 },
          );
        }
        if (openLibCalls === 2) {
          return new Response(JSON.stringify({ status: 'cancelled' }), { status: 200 });
        }
        if (openLibCalls === 3) {
          return new Response(JSON.stringify({ message: 'Unsupported extension' }), { status: 400 });
        }
        return new Response('', { status: 501 });
      },
      '/local-fs/save-circuit': (_url, init) => {
        expect(readJsonBody(init)).toEqual({
          base64: 'QUJD',
          suggestedName: 'saved.ipes',
          currentPath: 'C:\\proj\\washer.ipes',
        });
        return new Response(JSON.stringify({ status: 'saved', path: 'C:\\proj\\saved.ipes' }), {
          status: 200,
        });
      },
      '/local-fs/save-file': (_url, init) => {
        expect(readJsonBody(init)).toEqual({
          path: 'C:\\proj\\saved.ipes',
          base64: 'QUJD',
        });
        return new Response(JSON.stringify({ saved: true }), { status: 200 });
      },
      '/local-fs/read-ipes': (_url, init) => {
        readIpesCalls += 1;
        expect(readJsonBody(init)).toEqual({ path: 'C:\\proj\\saved.ipes' });
        if (readIpesCalls === 1) {
          return new Response(
            JSON.stringify({
              status: 'picked',
              name: 'saved.ipes',
              path: 'C:\\proj\\saved.ipes',
              base64: 'QUJD',
            }),
            { status: 200 },
          );
        }
        if (readIpesCalls === 2) {
          return new Response(JSON.stringify({ message: 'Permission denied' }), { status: 500 });
        }
        return new Response('', { status: 501 });
      },
    });

    // First successful /local-fs/* call marks bridge available and notifies listeners
    expect(await openFileNative('C:\\prev\\a.ipes')).toEqual({
      name: 'washer.ipes',
      path: 'C:\\proj\\washer.ipes',
      base64: 'QUJD',
    });
    expect(listener).toHaveBeenCalledTimes(1);
    expect(hasDiskFileAccess('C:\\proj\\saved.ipes')).toBe(true);
    expect(hasActiveFileTarget('C:\\proj\\saved.ipes')).toBe(true);
    expect(hasDiskFileAccess('bare.ipes')).toBe(false);

    // cancelled does not fall back to showOpenFilePicker
    const pickerSpy = vi.fn();
    (scope as { showOpenFilePicker?: unknown }).showOpenFilePicker = pickerSpy;
    expect(await openFileNative()).toBeNull();
    expect(pickerSpy).not.toHaveBeenCalled();

    // 501 falls back to showOpenFilePicker
    pickerSpy.mockResolvedValueOnce([
      {
        name: 'fallback.ipes',
        getFile: async () => ({
          name: 'fallback.ipes',
          arrayBuffer: async () => new Uint8Array([65]).buffer,
        }),
        createWritable: async () => ({ write: async () => {}, close: async () => {} }),
      },
    ]);
    expect(await openFileNative()).toEqual({
      name: 'fallback.ipes',
      base64: 'QQ==',
      path: 'fallback.ipes',
    });

    // openNativeLibraryNative picked / cancelled / error / unavailable
    expect(await openNativeLibraryNative('C:\\proj\\washer.ipes')).toEqual({
      status: 'picked',
      payload: { name: 'ctrl.dll', path: 'C:\\proj\\ctrl.dll', base64: 'TVo=' },
    });
    expect(await openNativeLibraryNative('C:\\proj\\washer.ipes')).toEqual({
      status: 'cancelled',
    });
    expect(await openNativeLibraryNative('C:\\proj\\washer.ipes')).toEqual({
      status: 'error',
      message: 'Unsupported extension',
    });
    expect(await openNativeLibraryNative('C:\\proj\\washer.ipes')).toEqual({
      status: 'unavailable',
    });

    // saveFileNative / saveFileDirectNative / readIpesFileNative
    expect(await saveFileNative('QUJD', 'saved.ipes', 'C:\\proj\\washer.ipes')).toBe(
      'C:\\proj\\saved.ipes',
    );
    expect(await saveFileDirectNative('C:\\proj\\saved.ipes', 'QUJD')).toBe(true);
    expect(await readIpesFileNative('C:\\proj\\saved.ipes', 'saved.ipes')).toEqual({
      name: 'saved.ipes',
      path: 'C:\\proj\\saved.ipes',
      base64: 'QUJD',
    });

    // Backend error on readIpesFileNative propagates instead of returning null
    await expect(readIpesFileNative('C:\\proj\\saved.ipes', 'saved.ipes')).rejects.toThrow(
      'Permission denied',
    );

    // Unavailable (501) on readIpesFileNative falls through to null
    expect(await readIpesFileNative('C:\\proj\\saved.ipes', 'saved.ipes')).toBeNull();

    expect(fetchMock).toHaveBeenCalled();
    unsub();
  });

  it('returns null on read-ipes 404 while still throwing on 400/500', async () => {
    let calls = 0;
    mockFetchByPath({
      '/local-fs/read-ipes': () => {
        calls += 1;
        if (calls === 1) return new Response(JSON.stringify({ message: 'File not found' }), { status: 404 });
        if (calls === 2) return new Response(JSON.stringify({ message: 'Bad path' }), { status: 400 });
        return new Response(JSON.stringify({ message: 'IO failure' }), { status: 500 });
      },
    });

    expect(await readIpesFileNative('C:\\proj\\missing.ipes', 'missing.ipes')).toBeNull();
    await expect(readIpesFileNative('C:\\proj\\bad.ipes', 'bad.ipes')).rejects.toThrow('Bad path');
    await expect(readIpesFileNative('C:\\proj\\io.ipes', 'io.ipes')).rejects.toThrow('IO failure');
  });

  it('distinguishes loopback-guard 403 from path-authorization 403 on saveFileDirectNative', async () => {
    let calls = 0;
    mockFetchByPath({
      '/local-fs/capabilities': () =>
        new Response(JSON.stringify({ available: true }), { status: 200 }),
      '/local-fs/save-file': () => {
        calls += 1;
        if (calls === 1) {
          return new Response(
            JSON.stringify({ message: 'Target directory is not approved' }),
            { status: 403, headers: { 'Content-Type': 'application/json' } },
          );
        }
        if (calls === 2) {
          return new Response(
            JSON.stringify({ message: 'Loopback only' }),
            {
              status: 403,
              headers: {
                'Content-Type': 'application/json',
                'X-Gecko-Local-Fs-Guard': 'rejected',
              },
            },
          );
        }
        if (calls === 3) {
          return new Response('', { status: 501 });
        }
        throw new TypeError('Failed to fetch');
      },
      '/local-fs/read-ipes': () =>
        new Response(JSON.stringify({ message: 'Not found' }), { status: 404 }),
    });

    expect(await probeLocalFsBridge()).toBe(true);
    expect(getLocalFsAvailableSnapshot()).toBe(true);

    // read-ipes 404 (not_found) must keep bridge marked available
    expect(await readIpesFileNative('C:\\proj\\missing.ipes', 'missing.ipes')).toBeNull();
    expect(getLocalFsAvailableSnapshot()).toBe(true);
    expect(hasDiskFileAccess('C:\\proj\\ctrl.h')).toBe(true);

    // path-authorization 403 must throw and keep bridge marked available
    await expect(saveFileDirectNative('C:\\unapproved\\ctrl.h', 'QUJD')).rejects.toThrow(
      'Target directory is not approved',
    );
    expect(getLocalFsAvailableSnapshot()).toBe(true);
    expect(hasDiskFileAccess('C:\\proj\\ctrl.h')).toBe(true);

    // loopback-guard 403 must flip bridge unavailable
    expect(await saveFileDirectNative('C:\\proj\\ctrl.h', 'QUJD')).toBe(false);
    expect(getLocalFsAvailableSnapshot()).toBe(false);
    expect(hasDiskFileAccess('C:\\proj\\ctrl.h')).toBe(false);

    // re-enable and verify 501 flips bridge unavailable
    resetLocalFsCacheForTests();
    expect(await probeLocalFsBridge()).toBe(true);
    expect(await saveFileDirectNative('C:\\proj\\ctrl.h', 'QUJD')).toBe(false);
    expect(getLocalFsAvailableSnapshot()).toBe(false);

    // re-enable and verify network error flips bridge unavailable
    resetLocalFsCacheForTests();
    expect(await probeLocalFsBridge()).toBe(true);
    expect(await saveFileDirectNative('C:\\proj\\ctrl.h', 'QUJD')).toBe(false);
    expect(getLocalFsAvailableSnapshot()).toBe(false);
  });
});
