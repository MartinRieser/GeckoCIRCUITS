/**
 * Error boundary + Suspense wrapper for React.lazy chunks.
 * Prevents a failed dynamic import or render error from crashing the entire
 * workspace and provides lightweight loading feedback on first open.
 */
import { Component, Suspense, type ErrorInfo, type ReactNode } from 'react';

interface LazyBoundaryProps {
  /** Human-readable label shown while loading or if an error occurs. */
  label: string;
  /** Optional custom Suspense fallback. Defaults to a compact loading message. */
  fallback?: ReactNode;
  /** When true, renders loading/error UI inside a modal backdrop. */
  modal?: boolean;
  /** Optional callback to dismiss a modal when an error occurs. */
  onClose?: () => void;
  /**
   * Optional override for the recovery action. For chunk-load errors, defaults
   * to `window.location.reload()` because `React.lazy` caches rejected imports.
   */
  onRetry?: () => void;
  /**
   * Optional identity key. When this value changes while the boundary is in an
   * error state, the boundary clears the error without remounting healthy trees.
   */
  resetKey?: string | number;
  children: ReactNode;
}

interface LazyBoundaryState {
  hasError: boolean;
  isChunkError: boolean;
}

const CHUNK_ERROR_PATTERN =
  /dynamically imported module|importing a module script|loading chunk|failed to fetch/i;

export function isChunkLoadError(error: unknown): boolean {
  if (!(error instanceof Error)) return false;
  return error.name === 'ChunkLoadError' || CHUNK_ERROR_PATTERN.test(error.message);
}

export class LazyBoundary extends Component<LazyBoundaryProps, LazyBoundaryState> {
  state: LazyBoundaryState = { hasError: false, isChunkError: false };

  static getDerivedStateFromError(error: Error): LazyBoundaryState {
    return { hasError: true, isChunkError: isChunkLoadError(error) };
  }

  componentDidUpdate(prevProps: LazyBoundaryProps): void {
    if (this.state.hasError && prevProps.resetKey !== this.props.resetKey) {
      this.setState({ hasError: false, isChunkError: false });
    }
  }

  componentDidCatch(error: Error, info: ErrorInfo): void {
    console.error(`[LazyBoundary] Error in "${this.props.label}":`, error, info);
  }

  private handleRecover = (): void => {
    if (this.state.isChunkError) {
      if (this.props.onRetry) {
        this.props.onRetry();
      } else {
        window.location.reload();
      }
      return;
    }

    if (this.props.onRetry) {
      this.props.onRetry();
    }
    this.setState({ hasError: false, isChunkError: false });
  };

  render(): ReactNode {
    const { label, fallback, modal, onClose, children } = this.props;

    if (this.state.hasError) {
      const message = this.state.isChunkError
        ? `Failed to load ${label}.`
        : `Something went wrong in ${label}.`;
      const actionLabel = this.state.isChunkError ? 'Reload' : 'Retry';

      const errorBox = (
        <div
          className="dso-panel-loading"
          role="alert"
          style={{
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'center',
            gap: '8px',
          }}
        >
          <span>{message}</span>
          <div style={{ display: 'flex', gap: '8px' }}>
            <button type="button" className="nav-btn" onClick={this.handleRecover}>
              {actionLabel}
            </button>
            {onClose && (
              <button type="button" className="nav-btn" onClick={onClose}>
                Close
              </button>
            )}
          </div>
        </div>
      );

      if (modal) {
        return (
          <div
            className="modal-backdrop"
            onClick={(e) => {
              if (e.target === e.currentTarget && onClose) onClose();
            }}
          >
            <div className="shortcuts-modal" style={{ maxWidth: 360 }}>
              {errorBox}
            </div>
          </div>
        );
      }

      return errorBox;
    }

    const defaultFallback = modal ? (
      <div className="modal-backdrop">
        <div className="shortcuts-modal" style={{ maxWidth: 320 }}>
          <div className="dso-panel-loading">Loading {label}…</div>
        </div>
      </div>
    ) : (
      <div className="dso-panel-loading">Loading {label}…</div>
    );

    return <Suspense fallback={fallback ?? defaultFallback}>{children}</Suspense>;
  }
}
