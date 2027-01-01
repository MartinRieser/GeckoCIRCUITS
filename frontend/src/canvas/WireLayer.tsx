/**
 * Memoized schematic wire, junction dot, and dangling endpoint rendering layer.
 * Preserves exact SVG markup, class names, z-order, and interaction handlers
 * extracted from Sheet.tsx.
 */
import { memo } from 'react';
import type { MouseEvent as ReactMouseEvent } from 'react';
import type { EditorWire, Point } from '../model/types';
import type { ElectricalNet } from './netHighlight';
import { orthogonalizePolyline, simplifyCorners } from './WireRouter';

export interface WireLayerProps {
  wires: EditorWire[];
  dpix: number;
  selectedWire: number | null;
  activeNet: ElectricalNet | null;
  showEnergyView: boolean;
  wirePowerW: Map<number, number> | null;
  maxAbsPowerW: number;
  junctionDots: Point[];
  danglingEndpoints: Point[];
  onWireMouseEnter: (wireIndex: number) => void;
  onWireMouseLeave: (wireIndex: number) => void;
  onWireMouseDown: (wire: EditorWire, e: ReactMouseEvent<SVGPolylineElement>) => void;
  onWireDoubleClick: (wire: EditorWire, e: ReactMouseEvent<SVGPolylineElement>) => void;
  onWireContextMenu: (wire: EditorWire, e: ReactMouseEvent<SVGPolylineElement>) => void;
  onStartSegmentDrag: (
    wireIndex: number,
    segmentIndex: number,
    corners: number[][],
    e: ReactMouseEvent<SVGLineElement>,
  ) => void;
  onStartEndpointDrag: (
    wireIndex: number,
    endpointIndex: 0 | 1,
    corners: number[][],
    e: ReactMouseEvent<SVGCircleElement>,
  ) => void;
}

export const WireLayer = memo(function WireLayer({
  wires,
  dpix,
  selectedWire,
  activeNet,
  showEnergyView,
  wirePowerW,
  maxAbsPowerW,
  junctionDots,
  danglingEndpoints,
  onWireMouseEnter,
  onWireMouseLeave,
  onWireMouseDown,
  onWireDoubleClick,
  onWireContextMenu,
  onStartSegmentDrag,
  onStartEndpointDrag,
}: WireLayerProps) {
  return (
    <>
      {/* Wires */}
      <g className="wires">
        {/* Energy View power-flow band underlay */}
        {showEnergyView &&
          wirePowerW &&
          wires.map((wire) => {
            const power = wirePowerW.get(wire.index);
            if (!power || power <= 0) return null;
            const maxP = Math.max(1e-3, maxAbsPowerW || power);
            const bandWidth = 5 + (power / maxP) * 9;
            const orthoPts = orthogonalizePolyline(wire.points);
            const pointsStr = orthoPts.map((p) => `${p[0] * dpix},${p[1] * dpix}`).join(' ');
            return (
              <polyline
                key={`energy-band-${wire.index}`}
                points={pointsStr}
                fill="none"
                className="energy-flow-band"
                strokeWidth={bandWidth}
                strokeLinecap="round"
                strokeLinejoin="round"
              />
            );
          })}
        {/* Casing pass: a sheet-colored underlay under every wire, so two
            wires that do overlap read as a stroke/casing/stroke sandwich
            instead of one line. Painted before all visible strokes. */}
        {wires.map((wire) => {
          const casingPts = orthogonalizePolyline(wire.points);
          const casingStr = casingPts.map((p) => `${p[0] * dpix},${p[1] * dpix}`).join(' ');
          const isNetHighlighted = activeNet?.wireIndices.has(wire.index) ?? false;
          return (
            <polyline
              key={`casing-${wire.index}`}
              points={casingStr}
              className={`wire-casing${isNetHighlighted ? ' net-highlighted' : ''}`}
            />
          );
        })}
        {wires.map((wire) => {
          const orthoPts = orthogonalizePolyline(wire.points);
          const pointsStr = orthoPts.map((p) => `${p[0] * dpix},${p[1] * dpix}`).join(' ');
          const isSelected = wire.index === selectedWire;
          const isNetHighlighted = activeNet?.wireIndices.has(wire.index) ?? false;
          const corners = isSelected ? simplifyCorners(wire.points) : [];
          return (
            <g
              key={wire.index}
              className={`wire-group${isSelected ? ' selected' : ''}${isNetHighlighted ? ' net-highlighted' : ''}`}
            >
              <polyline
                points={pointsStr}
                className={`wire wire-${wire.type || 'LK'}${isSelected ? ' selected' : ''}${isNetHighlighted ? ' net-highlighted' : ''}`}
              />
              <polyline
                points={pointsStr}
                className="wire-hit"
                onMouseEnter={() => onWireMouseEnter(wire.index)}
                onMouseLeave={() => onWireMouseLeave(wire.index)}
                onMouseDown={(e) => onWireMouseDown(wire, e)}
                onDoubleClick={(e) => onWireDoubleClick(wire, e)}
                onContextMenu={(e) => onWireContextMenu(wire, e)}
              />

              {/* Handles and Segment Drag Hit Bars for Selected Wire */}
              {isSelected && corners.length >= 2 && (
                <g className="wire-handles">
                  {/* Segment hit bars for sliding orthogonal segments */}
                  {corners.slice(0, -1).map((p1, segIdx) => {
                    const p2 = corners[segIdx + 1];
                    const isH = p1[1] === p2[1];
                    return (
                      <line
                        key={`seg-${segIdx}`}
                        x1={p1[0] * dpix}
                        y1={p1[1] * dpix}
                        x2={p2[0] * dpix}
                        y2={p2[1] * dpix}
                        className="wire-segment-drag-bar"
                        stroke="transparent"
                        strokeWidth={14}
                        style={{ cursor: isH ? 'ns-resize' : 'ew-resize' }}
                        onMouseDown={(e) => onStartSegmentDrag(wire.index, segIdx, corners, e)}
                      />
                    );
                  })}

                  {/* Start Endpoint handle */}
                  <circle
                    cx={corners[0][0] * dpix}
                    cy={corners[0][1] * dpix}
                    r={5.5}
                    className="wire-handle wire-endpoint-handle"
                    style={{ cursor: 'move' }}
                    onMouseDown={(e) => onStartEndpointDrag(wire.index, 0, corners, e)}
                  />

                  {/* End Endpoint handle */}
                  <circle
                    cx={corners[corners.length - 1][0] * dpix}
                    cy={corners[corners.length - 1][1] * dpix}
                    r={5.5}
                    className="wire-handle wire-endpoint-handle"
                    style={{ cursor: 'move' }}
                    onMouseDown={(e) => onStartEndpointDrag(wire.index, 1, corners, e)}
                  />
                </g>
              )}
            </g>
          );
        })}
      </g>

      {/* Wire Junction Connection Dots */}
      <g className="junction-dots" pointerEvents="none">
        {junctionDots.map((pt, i) => {
          const isNetHighlighted = activeNet?.pointKeys.has(`${pt.x},${pt.y}`) ?? false;
          return (
            <circle
              key={i}
              cx={pt.x * dpix}
              cy={pt.y * dpix}
              r={isNetHighlighted ? 4.5 : 3.6}
              className={`junction-dot${isNetHighlighted ? ' net-highlighted' : ''}`}
            />
          );
        })}
      </g>

      {/* Dangling (Unconnected Open-Circuit) Wire Endpoints */}
      <g className="dangling-endpoints" pointerEvents="none">
        {danglingEndpoints.map((pt, i) => (
          <g key={`dangling-${i}`} transform={`translate(${pt.x * dpix}, ${pt.y * dpix})`}>
            <rect
              x={-4}
              y={-4}
              width={8}
              height={8}
              rx={1.5}
              className="wire-dangling-box"
            />
            <line x1={-2.5} y1={-2.5} x2={2.5} y2={2.5} className="wire-dangling-cross" />
            <line x1={-2.5} y1={2.5} x2={2.5} y2={-2.5} className="wire-dangling-cross" />
          </g>
        ))}
      </g>
    </>
  );
});
