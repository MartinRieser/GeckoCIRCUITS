/**
 * Tabbed Power Electronics Design Calculators modal (Buck, Boost, LLC, LC Filter,
 * Heatsink/Tj, Voltage Divider) with E24 recommendations and Apply-to-Component.
 */
import { useEffect, useMemo, useState } from 'react';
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

/** Props for the {@link CalculatorsModal} power-electronics design calculator dialog. */
export interface CalculatorsModalProps {
  /** Whether the modal is visible. */
  isOpen: boolean;
  /** Closes the modal. */
  onClose: () => void;
  /** Currently selected schematic component for direct parameter application. */
  selectedComponent?: EditorComponent | null;
  /** Applies a calculated parameter value to `compName`. */
  onApplyValue?: (compName: string, paramKey: string, value: number) => void;
}

interface ApplyOption {
  id: string;
  key: string;
  value: number;
  label: string;
  buttonText: string;
}

const TABS: { id: CalcTab; label: string }[] = [
  { id: 'buck', label: 'Buck Stage' },
  { id: 'boost', label: 'Boost Stage' },
  { id: 'llc', label: 'Half-Bridge LLC' },
  { id: 'lc-filter', label: 'LC / EMI Filter' },
  { id: 'heatsink', label: 'Heatsink / Tj' },
  { id: 'divider', label: 'Voltage Divider' },
];

/**
 * Interactive tabbed Power Electronics Design Calculators modal with E24 snapping,
 * draft-preserving numeric fields, copy-to-clipboard summary, and Apply-to-Component.
 */
export function CalculatorsModal({
  isOpen,
  onClose,
  selectedComponent,
  onApplyValue,
}: CalculatorsModalProps) {
  const [tab, setTab] = useState<CalcTab>('buck');
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [copied, setCopied] = useState(false);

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

  useEffect(() => {
    if (!isOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isOpen, onClose]);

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

  const applyOptions = useMemo<ApplyOption[]>(() => {
    if (!selectedComponent) return [];
    const out: ApplyOption[] = [];
    const pushIfValid = (id: string, key: string, rawVal: number, unit: string, roleLabel?: string) => {
      if (!Number.isFinite(rawVal) || rawVal <= 0) return;
      const val = Number(rawVal.toPrecision(4));
      const formatted = formatEngineeringValue(val, unit);
      out.push({
        id,
        key,
        value: val,
        label: formatted,
        buttonText: roleLabel
          ? `Apply ${roleLabel} (${formatted}) to ${selectedComponent.name}`
          : `Apply ${formatted} to ${selectedComponent.name}`,
      });
    };

    if (selectedComponent.family === 'THERM') {
      if (tab === 'heatsink' && heatRes.rThetaSaMax > 0) {
        pushIfValid('rth-sa', 'param0', heatRes.rThetaSaMax, 'K/W', 'Rθsa');
      }
      return out;
    }
    if (selectedComponent.family !== 'LK') return [];

    if (selectedComponent.type === LkComponentType.INDUCTOR) {
      if (tab === 'buck') pushIfValid('buck-l', 'param0', buckRes.inductanceH, 'H', 'L');
      else if (tab === 'boost') pushIfValid('boost-l', 'param0', boostRes.inductanceH, 'H', 'L');
      else if (tab === 'llc') {
        pushIfValid('llc-lr', 'param0', llcRes.lrH, 'H', 'Lr');
        pushIfValid('llc-lm', 'param0', llcRes.lmH, 'H', 'Lm');
      } else if (tab === 'lc-filter') {
        pushIfValid('lc-l', 'param0', lcRes.inductanceH, 'H', 'L');
      }
    } else if (selectedComponent.type === LkComponentType.CAPACITOR) {
      if (tab === 'buck') pushIfValid('buck-c', 'param0', buckRes.capacitanceF, 'F', 'C');
      else if (tab === 'boost') pushIfValid('boost-c', 'param0', boostRes.capacitanceF, 'F', 'C');
      else if (tab === 'llc') pushIfValid('llc-cr', 'param0', llcRes.crF, 'F', 'Cr');
      else if (tab === 'lc-filter') pushIfValid('lc-c', 'param0', lcRes.capacitanceF, 'F', 'C');
    } else if (selectedComponent.type === LkComponentType.RESISTOR) {
      if (tab === 'divider') {
        pushIfValid('div-rtop', 'param0', divRes.e24TopOhm, 'Ω', 'Rtop');
        pushIfValid('div-rbot', 'param0', divRes.e24BottomOhm, 'Ω', 'Rbot');
      } else if (tab === 'lc-filter') {
        pushIfValid('lc-z', 'param0', lc.zLoad, 'Ω', 'Zload');
      }
    }
    return out;
  }, [selectedComponent, tab, buckRes, boostRes, llcRes, lcRes, heatRes, divRes, lc.zLoad]);

  const summaryText = useMemo(() => {
    switch (tab) {
      case 'buck':
        return `Buck: D=${(buckRes.duty * 100).toFixed(1)}%, L=${formatEngineeringValue(buckRes.inductanceH, 'H')} (E24 ${formatEngineeringValue(buckRes.e24InductanceH, 'H')}), C=${formatEngineeringValue(buckRes.capacitanceF, 'F')} (E24 ${formatEngineeringValue(buckRes.e24CapacitanceF, 'F')}), IL_pk=${buckRes.ilPeakA.toFixed(2)}A, IL_rms=${buckRes.ilRmsA.toFixed(2)}A`;
      case 'boost':
        return `Boost: D=${(boostRes.duty * 100).toFixed(1)}%, L=${formatEngineeringValue(boostRes.inductanceH, 'H')} (E24 ${formatEngineeringValue(boostRes.e24InductanceH, 'H')}), C=${formatEngineeringValue(boostRes.capacitanceF, 'F')} (E24 ${formatEngineeringValue(boostRes.e24CapacitanceF, 'F')}), Iin=${boostRes.iinAvgA.toFixed(2)}A, IL_pk=${boostRes.ilPeakA.toFixed(2)}A, IL_rms=${boostRes.ilRmsA.toFixed(2)}A`;
      case 'llc':
        return `Half-Bridge LLC: n=${llcRes.turnsRatioN.toFixed(2)}:1, Rac=${llcRes.rAcOhm.toFixed(1)}Ω, Z0=${llcRes.z0Ohm.toFixed(1)}Ω, Lr=${formatEngineeringValue(llcRes.lrH, 'H')} (E24 ${formatEngineeringValue(llcRes.e24LrH, 'H')}), Cr=${formatEngineeringValue(llcRes.crF, 'F')} (E24 ${formatEngineeringValue(llcRes.e24CrF, 'F')}), Lm=${formatEngineeringValue(llcRes.lmH, 'H')} (E24 ${formatEngineeringValue(llcRes.e24LmH, 'H')}), fmin=${formatEngineeringValue(llcRes.fMinHz, 'Hz')}`;
      case 'lc-filter':
        return `Butterworth LC Filter: L=${formatEngineeringValue(lcRes.inductanceH, 'H')} (E24 ${formatEngineeringValue(lcRes.e24InductanceH, 'H')}), C=${formatEngineeringValue(lcRes.capacitanceF, 'F')} (E24 ${formatEngineeringValue(lcRes.e24CapacitanceF, 'F')}), Atten@10fc=-${lcRes.attenuationAt10xDb.toFixed(1)}dB`;
      case 'heatsink':
        return `Heatsink: Rθsa,max=${heatRes.rThetaSaMax.toFixed(2)}K/W, Tc,max=${heatRes.tCaseMaxC.toFixed(1)}°C, Tj(0K/W)=${heatRes.tJunctionAtZeroSaC.toFixed(1)}°C, Margin=${heatRes.marginC.toFixed(1)}°C`;
      case 'divider':
        return `Divider: Rtop=${formatEngineeringValue(divRes.e24TopOhm, 'Ω')}, Rbot=${formatEngineeringValue(divRes.e24BottomOhm, 'Ω')}, Vout=${divRes.actualVout.toFixed(3)}V (${divRes.errorPct >= 0 ? '+' : ''}${divRes.errorPct.toFixed(2)}%), Ploss=${formatEngineeringValue(divRes.powerDissW, 'W')}`;
    }
  }, [tab, buckRes, boostRes, llcRes, lcRes, heatRes, divRes]);

  if (!isOpen) return null;

  const numField = (label: string, val: number, onChange: (n: number) => void, step = 'any') => {
    const fieldKey = `${tab}:${label}`;
    const shown = fieldKey in drafts ? drafts[fieldKey] : (Number.isFinite(val) ? String(val) : '0');
    return (
      <label className="calc-field" key={fieldKey}>
        <span>{label}</span>
        <input
          type="number"
          step={step}
          value={shown}
          onChange={(e) => {
            const raw = e.target.value;
            setDrafts((prev) => ({ ...prev, [fieldKey]: raw }));
            const parsed = parseFloat(raw);
            if (Number.isFinite(parsed)) {
              onChange(parsed);
            }
          }}
          onBlur={() => {
            setDrafts((prev) => {
              const next = { ...prev };
              delete next[fieldKey];
              return next;
            });
          }}
        />
      </label>
    );
  };

  return (
    <div
      className="modal-backdrop"
      onClick={onClose}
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
                <div><strong>Iin / Peak / RMS:</strong> {boostRes.iinAvgA.toFixed(2)} A / {boostRes.ilPeakA.toFixed(2)} A / {boostRes.ilRmsA.toFixed(2)} A</div>
              </>
            )}
            {tab === 'llc' && (
              <>
                <div><strong>Turns Ratio (HB) n:</strong> {llcRes.turnsRatioN.toFixed(2)} : 1</div>
                <div><strong>Rac / Z0:</strong> {llcRes.rAcOhm.toFixed(1)} Ω / {llcRes.z0Ohm.toFixed(1)} Ω</div>
                <div><strong>Lr:</strong> {formatEngineeringValue(llcRes.lrH, 'H')} (E24: {formatEngineeringValue(llcRes.e24LrH, 'H')})</div>
                <div><strong>Cr:</strong> {formatEngineeringValue(llcRes.crF, 'F')} (E24: {formatEngineeringValue(llcRes.e24CrF, 'F')})</div>
                <div><strong>Lm:</strong> {formatEngineeringValue(llcRes.lmH, 'H')} (E24: {formatEngineeringValue(llcRes.e24LmH, 'H')})</div>
                <div><strong>f_min (series+Lm):</strong> {formatEngineeringValue(llcRes.fMinHz, 'Hz')}</div>
              </>
            )}
            {tab === 'lc-filter' && (
              <>
                <div><strong>Inductance L (Butterworth):</strong> {formatEngineeringValue(lcRes.inductanceH, 'H')} (E24: {formatEngineeringValue(lcRes.e24InductanceH, 'H')})</div>
                <div><strong>Capacitance C (Butterworth):</strong> {formatEngineeringValue(lcRes.capacitanceF, 'F')} (E24: {formatEngineeringValue(lcRes.e24CapacitanceF, 'F')})</div>
                <div><strong>Roll-off @ 10·fc:</strong> −{lcRes.attenuationAt10xDb.toFixed(2)} dB</div>
              </>
            )}
            {tab === 'heatsink' && (
              <>
                <div><strong>Max Heatsink Rθsa:</strong> {heatRes.rThetaSaMax.toFixed(2)} K/W</div>
                <div><strong>Max Case Temp Tc:</strong> {heatRes.tCaseMaxC.toFixed(1)} °C</div>
                <div><strong>Tj (0 K/W sink):</strong> {heatRes.tJunctionAtZeroSaC.toFixed(1)} °C</div>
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
          <button
            type="button"
            className="modal-btn secondary"
            data-testid="calc-copy-btn"
            onClick={() => {
              void navigator.clipboard?.writeText?.(summaryText);
              setCopied(true);
              setTimeout(() => setCopied(false), 1500);
            }}
          >
            {copied ? 'Copied' : 'Copy Summary'}
          </button>
          {onApplyValue &&
            selectedComponent &&
            applyOptions.map((opt) => (
              <button
                key={opt.id}
                type="button"
                className="modal-btn primary"
                data-testid={applyOptions.length === 1 ? 'calc-apply-btn' : `calc-apply-${opt.id}`}
                onClick={() => {
                  onApplyValue(selectedComponent.name, opt.key, opt.value);
                  onClose();
                }}
              >
                {opt.buttonText}
              </button>
            ))}
          <button type="button" className="modal-btn secondary" onClick={onClose}>
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
