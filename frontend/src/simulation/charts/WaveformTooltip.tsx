/**
 * Floating hover tooltip shared across waveform chart modes.
 */
import { formatSignificant, type ReadoutDigits } from '../axisFormat';

export interface WaveformTooltipProps {
  time: number[];
  hoverIndex: number;
  activeSignals: string[];
  signals: Record<string, number[]>;
  colorOf: (name: string) => string;
  digits?: ReadoutDigits;
}

/** Displays instantaneous time and signal values under the hover crosshair. */
export function WaveformTooltip({
  time,
  hoverIndex,
  activeSignals,
  signals,
  colorOf,
  digits = 'auto',
}: WaveformTooltipProps) {
  return (
    <div className="waveform-tooltip">
      <div className="tooltip-time">t = {formatSignificant(time[hoverIndex], 's', digits)}</div>
      {activeSignals.map((name) => {
        const val = signals[name]?.[hoverIndex];
        if (val === undefined) return null;
        const color = colorOf(name);
        return (
          <div key={name} className="tooltip-signal-row">
            <span className="tooltip-dot" style={{ backgroundColor: color }} />
            <span className="tooltip-name">{name}:</span>
            <span className="tooltip-val">{formatSignificant(val, '', digits)}</span>
          </div>
        );
      })}
    </div>
  );
}
