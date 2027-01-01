/**
 * Memoized schematic grid background layer.
 * Renders the dot-grid pattern (or flat background fill when grid is hidden).
 */
import { memo } from 'react';

export interface CanvasGridLayerProps {
  rawWidth: number;
  rawHeight: number;
  showGrid: boolean;
}

export const CanvasGridLayer = memo(function CanvasGridLayer({
  rawWidth,
  rawHeight,
  showGrid,
}: CanvasGridLayerProps) {
  return (
    <rect
      width={rawWidth}
      height={rawHeight}
      fill={showGrid ? 'url(#grid-dots)' : undefined}
      style={showGrid ? undefined : { fill: 'var(--bg)' }}
    />
  );
});
