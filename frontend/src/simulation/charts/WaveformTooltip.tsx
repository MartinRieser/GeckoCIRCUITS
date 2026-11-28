/**
 * Floating hover tooltip shared across waveform chart modes.
 */
import { formatEngineeringValue } from '../../model/componentSchema';

export interface WaveformTooltipProps {
  time: number[];
  hoverIndex: number;
  activeSignals: string[];
  signals: Record<string, number[]>;
  colorOf: (name: string) => string;
}

/** Displays instantaneous time and signal values under the hover crosshair. */
export function WaveformTooltip({
  time,
  hoverIndex,
  activeSignals,
  signals,
  colorOf,
}: WaveformTooltipProps) {
  return (
    <div className="waveform-tooltip">
      <div className="tooltip-time">t = {formatEngineeringValue(time[hoverIndex], 's')}</div>
      {activeSignals.map((name) => {
        const val = signals[name]?.[hoverIndex];
        if (val === undefined) return null;
        const color = colorOf(name);
        return (
          <div key={name} className="tooltip-signal-row">
            <span className="tooltip-dot" style={{ backgroundColor: color }} />
            <span className="tooltip-name">{name}:</span>
            <span className="tooltip-val">{formatEngineeringValue(val)}</span>
          </div>
        );
      })}
    </div>
  );
}
