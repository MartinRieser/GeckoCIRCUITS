import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  computeRelativePathIfUnderDir,
  isDesktop,
  openNativeLibraryNative,
  resolveNativeLibraryPath,
} from '../src/desktop';
import { editorReducer, initialState } from '../src/model/store';

describe('Desktop Tauri bridge & filePath handling', () => {
  const scope = globalThis as {
    __TAURI__?: unknown;
    __TAURI_INTERNALS__?: unknown;
  };

  afterEach(() => {
    delete scope.__TAURI__;
    delete scope.__TAURI_INTERNALS__;
  });

  it('detects Tauri desktop mode via either __TAURI__.core or __TAURI_INTERNALS__', () => {
    expect(isDesktop()).toBe(false);

    scope.__TAURI_INTERNALS__ = { invoke: async () => null };
    expect(isDesktop()).toBe(true);

    delete scope.__TAURI_INTERNALS__;
    scope.__TAURI__ = { core: { invoke: async () => null } };
    expect(isDesktop()).toBe(true);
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
});
