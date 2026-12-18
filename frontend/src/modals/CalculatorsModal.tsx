/**
 * Tabbed Power Electronics Design Calculators modal (Buck, Boost, LLC, LC Filter,
 * Heatsink/Tj, Voltage Divider) with E24 recommendations and Apply-to-Component.
 */
import { useMemo, useState } from 'react';
import type { EditorComponent } from '../model/types';
import { LkComponentType } from '../model/constants';
import { formatEngineeringValue } from '../model/componentSchema';
import {
  calcBoostStage,
  calcBuckStage,
  calcHeatsink,
  calcLcFilter,
  calcLlcTank,
  calcVoltageDivider,
} from '../tools/powerCalculators';

type CalcTab = 'buck' | 'boost' | 'llc' | 'lc-filter' | 'heatsink' | 'divider';

export interface CalculatorsModalProps {
  isOpen: boolean;
  onClose: () => void;
  selectedComponent?: EditorComponent | null;
  onApplyValue?: (compName: string, paramKey: string, value: number) => void;
}

const TABS: { id: CalcTab; label: string }[] = [
  { id: 'buck', label: 'Buck Stage' },
  { id: 'boost', label: 'Boost Stage' },
  { id: 'llc', label: 'LLC Tank' },
  { id: 'lc-filter', label: 'LC / EMI Filter' },
  { id: 'heatsink', label: 'Heatsink / Tj' },
  { id: 'divider', label: 'Voltage Divider' },
];

export function CalculatorsModal({
  isOpen,
  onClose,
  selectedComponent,
  onApplyValue,
}: CalculatorsModalProps) {
  const [tab, setTab] = useState<CalcTab>('buck');

  const [buck, setBuck] = useState({
    vin: 48,
    vout: 12,
    iout: 10,
    fsw: 100e3,
    rippleCurrentPct: 30,
    rippleVoltagePct: 1,
  });
  const [boost, setBoost] = useState({
    vin: 12,
    vout: 48,
    iout: 3,
    fsw: 100e3,
    rippleCurrentPct: 30,
    rippleVoltagePct: 1,
  });
  const [llc, setLlc] = useState({
    vinNominal: 400,
    vout: 48,
    pOut: 1000,
    fRes: 100e3,
    qFactor: 0.4,
    lnRatio: 5,
  });
  const [lc, setLc] = useState({ fCutoff: 10e3, zLoad: 10 });
  const [heat, setHeat] = useState({
    pLossW: 15,
    tAmbientC: 40,
    tJunctionMaxC: 125,
    rThetaJc: 0.8,
    rThetaCs: 0.4,
  });
  const [div, setDiv] = useState({ vin: 12, voutTarget: 3.3, rTotalTarget: 10e3 });

  const buckRes = useMemo(() => calcBuckStage(buck), [buck]);
  const boostRes = useMemo(() => calcBoostStage(boost), [boost]);
  const llcRes = useMemo(() => calcLlcTank(llc), [llc]);
  const lcRes = useMemo(() => calcLcFilter(lc), [lc]);
  const heatRes = useMemo(() => calcHeatsink(heat), [heat]);
  const divRes = useMemo(() => calcVoltageDivider(div), [div]);

  const activeWarnings =
    tab === 'buck'
      ? buckRes.warnings
      : tab === 'boost'
        ? boostRes.warnings
        : tab === 'llc'
          ? llcRes.warnings
          : tab === 'lc-filter'
            ? lcRes.warnings
            : tab === 'heatsink'
              ? heatRes.warnings
              : divRes.warnings;

  const applyTarget = useMemo(() => {
    if (!selectedComponent || selectedComponent.family !== 'LK') return null;
    if (selectedComponent.type === LkComponentType.INDUCTOR) {
      const val =
        tab === 'buck'
          ? buckRes.inductanceH
          : tab === 'boost'
            ? boostRes.inductanceH
            : tab === 'llc'
              ? llcRes.lrH
              : tab === 'lc-filter'
                ? lcRes.inductanceH
                : null;
      return val !== null ? { key: 'param0', value: Number(val.toPrecision(4)), label: formatEngineeringValue(val, 'H') } : null;
    }
    if (selectedComponent.type === LkComponentType.CAPACITOR) {
      const val =
        tab === 'buck'
          ? buckRes.capacitanceF
          : tab === 'boost'
            ? boostRes.capacitanceF
            : tab === 'llc'
              ? llcRes.crF
              : tab === 'lc-filter'
                ? lcRes.capacitanceF
                : null;
      return val !== null ? { key: 'param0', value: Number(val.toPrecision(4)), label: formatEngineeringValue(val, 'F') } : null;
    }
    if (selectedComponent.type === LkComponentType.RESISTOR) {
      const val = tab === 'divider' ? divRes.e24TopOhm : tab === 'lc-filter' ? lc.zLoad : null;
      return val !== null ? { key: 'param0', value: Number(val.toPrecision(4)), label: formatEngineeringValue(val, 'Ω') } : null;
    }
    return null;
  }, [selectedComponent, tab, buckRes, boostRes, llcRes, lcRes, divRes, lc.zLoad]);

  if (!isOpen) return null;

  const numField = (label: string, val: number, onChange: (n: number) => void, step = 'any') => (
    <label className="calc-field" key={label}>
      <span>{label}</span>
      <input
        type="number"
        step={step}
        value={Number.isFinite(val) ? val : 0}
        onChange={(e) => {
          const parsed = parseFloat(e.target.value);
          if (Number.isFinite(parsed)) onChange(parsed);
        }}
      />
    </label>
  );

  return (
    <div
      className="modal-backdrop"
      onClick={onClose}
      onKeyDown={(e) => {
        if (e.key === 'Escape') onClose();
      }}
      role="presentation"
    >
      <div
        className="modal-card calculators-modal"
        data-testid="calculators-modal"
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-labelledby="calculators-title"
      >
        <div className="modal-header">
          <div className="modal-title-group">
            <h2 id="calculators-title" className="modal-title">
              Power Electronics Design Calculators
            </h2>
          </div>
          <button type="button" className="modal-close-btn" onClick={onClose} aria-label="Close">
            ✕
          </button>
        </div>

        <div className="calc-tabs" role="tablist">
          {TABS.map((t) => (
            <button
              key={t.id}
              type="button"
              role="tab"
              aria-selected={tab === t.id}
              data-testid={`calc-tab-${t.id}`}
              className={`calc-tab${tab === t.id ? ' active' : ''}`}
              onClick={() => setTab(t.id)}
            >
              {t.label}
            </button>
          ))}
        </div>

        <div className="modal-body calc-body">
          <div className="calc-grid">
            {tab === 'buck' && (
              <>
                {numField('Vin (V)', buck.vin, (v) => setBuck({ ...buck, vin: v }))}
                {numField('Vout (V)', buck.vout, (v) => setBuck({ ...buck, vout: v }))}
                {numField('Iout (A)', buck.iout, (v) => setBuck({ ...buck, iout: v }))}
                {numField('fsw (Hz)', buck.fsw, (v) => setBuck({ ...buck, fsw: v }))}
                {numField('ΔIL (%)', buck.rippleCurrentPct, (v) => setBuck({ ...buck, rippleCurrentPct: v }))}
                {numField('ΔVout (%)', buck.rippleVoltagePct, (v) => setBuck({ ...buck, rippleVoltagePct: v }))}
              </>
            )}
            {tab === 'boost' && (
              <>
                {numField('Vin (V)', boost.vin, (v) => setBoost({ ...boost, vin: v }))}
                {numField('Vout (V)', boost.vout, (v) => setBoost({ ...boost, vout: v }))}
                {numField('Iout (A)', boost.iout, (v) => setBoost({ ...boost, iout: v }))}
                {numField('fsw (Hz)', boost.fsw, (v) => setBoost({ ...boost, fsw: v }))}
                {numField('ΔIL (%)', boost.rippleCurrentPct, (v) => setBoost({ ...boost, rippleCurrentPct: v }))}
                {numField('ΔVout (%)', boost.rippleVoltagePct, (v) => setBoost({ ...boost, rippleVoltagePct: v }))}
              </>
            )}
            {tab === 'llc' && (
              <>
                {numField('Vin Nominal (V)', llc.vinNominal, (v) => setLlc({ ...llc, vinNominal: v }))}
                {numField('Vout (V)', llc.vout, (v) => setLlc({ ...llc, vout: v }))}
                {numField('Pout (W)', llc.pOut, (v) => setLlc({ ...llc, pOut: v }))}
                {numField('fr (Hz)', llc.fRes, (v) => setLlc({ ...llc, fRes: v }))}
                {numField('Quality Q', llc.qFactor, (v) => setLlc({ ...llc, qFactor: v }), '0.05')}
                {numField('Ratio Ln = Lm/Lr', llc.lnRatio, (v) => setLlc({ ...llc, lnRatio: v }), '0.5')}
              </>
            )}
            {tab === 'lc-filter' && (
              <>
                {numField('Cutoff fc (Hz)', lc.fCutoff, (v) => setLc({ ...lc, fCutoff: v }))}
                {numField('Zload (Ω)', lc.zLoad, (v) => setLc({ ...lc, zLoad: v }))}
              </>
            )}
            {tab === 'heatsink' && (
              <>
                {numField('Loss Power P (W)', heat.pLossW, (v) => setHeat({ ...heat, pLossW: v }))}
                {numField('Ambient Ta (°C)', heat.tAmbientC, (v) => setHeat({ ...heat, tAmbientC: v }))}
                {numField('Max Tj (°C)', heat.tJunctionMaxC, (v) => setHeat({ ...heat, tJunctionMaxC: v }))}
                {numField('Rθjc (K/W)', heat.rThetaJc, (v) => setHeat({ ...heat, rThetaJc: v }), '0.1')}
                {numField('Rθcs (K/W)', heat.rThetaCs, (v) => setHeat({ ...heat, rThetaCs: v }), '0.1')}
              </>
            )}
            {tab === 'divider' && (
              <>
                {numField('Vin (V)', div.vin, (v) => setDiv({ ...div, vin: v }))}
                {numField('Target Vout (V)', div.voutTarget, (v) => setDiv({ ...div, voutTarget: v }), '0.1')}
                {numField('Target Rtotal (Ω)', div.rTotalTarget, (v) => setDiv({ ...div, rTotalTarget: v }))}
              </>
            )}
          </div>

          <div className="calc-results" data-testid="calc-results">
            {tab === 'buck' && (
              <>
                <div><strong>Duty D:</strong> {(buckRes.duty * 100).toFixed(1)}%</div>
                <div><strong>Inductance L:</strong> {formatEngineeringValue(buckRes.inductanceH, 'H')} (E24: {formatEngineeringValue(buckRes.e24InductanceH, 'H')})</div>
                <div><strong>Capacitance C:</strong> {formatEngineeringValue(buckRes.capacitanceF, 'F')} (E24: {formatEngineeringValue(buckRes.e24CapacitanceF, 'F')})</div>
                <div><strong>IL Peak / RMS:</strong> {buckRes.ilPeakA.toFixed(2)} A / {buckRes.ilRmsA.toFixed(2)} A</div>
              </>
            )}
            {tab === 'boost' && (
              <>
                <div><strong>Duty D:</strong> {(boostRes.duty * 100).toFixed(1)}%</div>
                <div><strong>Inductance L:</strong> {formatEngineeringValue(boostRes.inductanceH, 'H')} (E24: {formatEngineeringValue(boostRes.e24InductanceH, 'H')})</div>
                <div><strong>Capacitance C:</strong> {formatEngineeringValue(boostRes.capacitanceF, 'F')} (E24: {formatEngineeringValue(boostRes.e24CapacitanceF, 'F')})</div>
                <div><strong>Iin Avg / IL Peak:</strong> {boostRes.iinAvgA.toFixed(2)} A / {boostRes.ilPeakA.toFixed(2)} A</div>
              </>
            )}
            {tab === 'llc' && (
              <>
                <div><strong>Turns Ratio n:</strong> {llcRes.turnsRatioN.toFixed(2)} : 1</div>
                <div><strong>Rac / Z0:</strong> {llcRes.rAcOhm.toFixed(1)} Ω / {llcRes.z0Ohm.toFixed(1)} Ω</div>
                <div><strong>Lr / Cr / Lm:</strong> {formatEngineeringValue(llcRes.lrH, 'H')} / {formatEngineeringValue(llcRes.crF, 'F')} / {formatEngineeringValue(llcRes.lmH, 'H')}</div>
                <div><strong>f_min (series+Lm):</strong> {formatEngineeringValue(llcRes.fMinHz, 'Hz')}</div>
              </>
            )}
            {tab === 'lc-filter' && (
              <>
                <div><strong>Inductance L:</strong> {formatEngineeringValue(lcRes.inductanceH, 'H')} (E24: {formatEngineeringValue(lcRes.e24InductanceH, 'H')})</div>
                <div><strong>Capacitance C:</strong> {formatEngineeringValue(lcRes.capacitanceF, 'F')} (E24: {formatEngineeringValue(lcRes.e24CapacitanceF, 'F')})</div>
                <div><strong>Roll-off @ 10·fc:</strong> −{lcRes.attenuationAt10xDb} dB</div>
              </>
            )}
            {tab === 'heatsink' && (
              <>
                <div><strong>Max Heatsink Rθsa:</strong> {heatRes.rThetaSaMax.toFixed(2)} K/W</div>
                <div><strong>Max Case Temp Tc:</strong> {heatRes.tCaseMaxC.toFixed(1)} °C</div>
                <div><strong>Temp Margin (0 K/W):</strong> {heatRes.marginC.toFixed(1)} °C</div>
              </>
            )}
            {tab === 'divider' && (
              <>
                <div><strong>Rtop (E24):</strong> {formatEngineeringValue(divRes.rTopOhm, 'Ω')} → {formatEngineeringValue(divRes.e24TopOhm, 'Ω')}</div>
                <div><strong>Rbot (E24):</strong> {formatEngineeringValue(divRes.rBottomOhm, 'Ω')} → {formatEngineeringValue(divRes.e24BottomOhm, 'Ω')}</div>
                <div><strong>E24 Vout / Error:</strong> {divRes.actualVout.toFixed(3)} V ({divRes.errorPct >= 0 ? '+' : ''}{divRes.errorPct.toFixed(2)}%)</div>
                <div><strong>Power Loss:</strong> {formatEngineeringValue(divRes.powerDissW, 'W')}</div>
              </>
            )}
          </div>

          {activeWarnings.length > 0 && (
            <div className="calc-warning" role="alert">
              {activeWarnings.map((w) => (
                <div key={w}>⚠ {w}</div>
              ))}
            </div>
          )}
        </div>

        <div className="modal-footer">
          {applyTarget && onApplyValue && selectedComponent && (
            <button
              type="button"
              className="modal-btn primary"
              data-testid="calc-apply-btn"
              onClick={() => {
                onApplyValue(selectedComponent.name, applyTarget.key, applyTarget.value);
                onClose();
              }}
            >
              Apply {applyTarget.label} to {selectedComponent.name}
            </button>
          )}
          <button type="button" className="modal-btn secondary" onClick={onClose}>
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
