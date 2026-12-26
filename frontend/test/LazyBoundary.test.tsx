// @vitest-environment jsdom
import { lazy, type ReactElement } from 'react';
import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { LazyBoundary, isChunkLoadError } from '../src/LazyBoundary';

function ThrowingChild({ error }: { error: Error }): never {
  throw error;
}

describe('LazyBoundary', () => {
  let consoleErrorSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    consoleErrorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
  });

  afterEach(() => {
    consoleErrorSpy.mockRestore();
    cleanup();
  });

  it('classifies chunk-load errors accurately', () => {
    const chunkErr = new Error('Failed to fetch dynamically imported module');
    expect(isChunkLoadError(chunkErr)).toBe(true);

    const namedErr = new Error('oops');
    namedErr.name = 'ChunkLoadError';
    expect(isChunkLoadError(namedErr)).toBe(true);

    expect(isChunkLoadError(new Error('Cannot read properties of undefined'))).toBe(false);
    expect(isChunkLoadError('not an error')).toBe(false);
  });

  it('renders children when there is no error', () => {
    render(
      <LazyBoundary label="Scope View">
        <div>Ready Content</div>
      </LazyBoundary>,
    );
    expect(screen.getByText('Ready Content')).not.toBeNull();
  });

  it('renders default and custom Suspense fallbacks', async () => {
    let resolveLazy!: (mod: { default: () => ReactElement }) => void;
    const Pending = lazy(
      () =>
        new Promise<{ default: () => ReactElement }>((resolve) => {
          resolveLazy = resolve;
        }),
    );

    const { rerender } = render(
      <LazyBoundary label="Scope View">
        <Pending />
      </LazyBoundary>,
    );
    expect(screen.getByText('Loading Scope View…')).not.toBeNull();

    rerender(
      <LazyBoundary label="Scope View" fallback={<div>Custom Spinner</div>}>
        <Pending />
      </LazyBoundary>,
    );
    expect(screen.getByText('Custom Spinner')).not.toBeNull();

    resolveLazy({ default: () => <div>Loaded View</div> });
    expect(await screen.findByText('Loaded View')).not.toBeNull();
  });

  it('renders render-error copy and retries by clearing error state', () => {
    let shouldThrow = true;
    function Flaky() {
      if (shouldThrow) throw new Error('boom');
      return <div>Recovered</div>;
    }

    render(
      <LazyBoundary label="Script Editor">
        <Flaky />
      </LazyBoundary>,
    );

    expect(screen.getByRole('alert').textContent).toContain(
      'Something went wrong in Script Editor.',
    );

    shouldThrow = false;
    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(screen.getByText('Recovered')).not.toBeNull();
  });

  it('renders chunk-load copy and invokes onRetry on Reload', () => {
    const onRetry = vi.fn();
    render(
      <LazyBoundary label="Scope View" onRetry={onRetry}>
        <ThrowingChild error={new Error('Failed to fetch dynamically imported module')} />
      </LazyBoundary>,
    );

    expect(screen.getByRole('alert').textContent).toContain('Failed to load Scope View.');
    fireEvent.click(screen.getByRole('button', { name: 'Reload' }));
    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it('renders modal backdrop for loading/error and calls onClose', () => {
    const onClose = vi.fn();
    const { container } = render(
      <LazyBoundary label="Settings" modal onClose={onClose}>
        <ThrowingChild error={new Error('Loading chunk 42 failed')} />
      </LazyBoundary>,
    );

    expect(container.querySelector('.modal-backdrop')).not.toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Close' }));
    expect(onClose).toHaveBeenCalledTimes(1);

    fireEvent.click(container.querySelector('.modal-backdrop')!);
    expect(onClose).toHaveBeenCalledTimes(2);
  });

  it('resets error state when resetKey changes', () => {
    function Guarded({ shouldFail }: { shouldFail: boolean }) {
      if (shouldFail) throw new Error('tab error');
      return <div>Healthy Tab</div>;
    }

    const { rerender } = render(
      <LazyBoundary label="Script Editor" resetKey="tab-1">
        <Guarded shouldFail />
      </LazyBoundary>,
    );
    expect(screen.getByRole('alert')).not.toBeNull();

    rerender(
      <LazyBoundary label="Script Editor" resetKey="tab-2">
        <Guarded shouldFail={false} />
      </LazyBoundary>,
    );
    expect(screen.getByText('Healthy Tab')).not.toBeNull();
  });
});
