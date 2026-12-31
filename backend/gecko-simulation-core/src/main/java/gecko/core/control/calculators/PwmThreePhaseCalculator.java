/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE. See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS. If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.control.calculators;

/**
 * Three-phase PWM peripheral block ({@code CTRL_PWM_3PH}, type 1059) emulating
 * an embedded microcontroller motor-control timer (e.g. STM32 TIM1 / TI C2000 ePWM).
 *
 * <p><strong>Inputs (6):</strong> {@code [0]=d_u, [1]=d_v, [2]=d_w} (duty cycles in [0, 1] or
 * [0, 100%] when {@code dutyScaleMode = DUTY_SCALE_PERCENT}),
 * {@code [3]=enable/mode} ({@code <= 0.5}: all 6 switches OFF, {@code (0.5, 1.5]}: complementary PWM,
 * {@code > 1.5}: static low-sides ON with dead-time interlock),
 * {@code [4]=phi_s1} (optional dynamic first sample phase in [0, 1) for single-shunt reconstruction),
 * {@code [5]=phi_s2} (optional dynamic second sample phase in [0, 1)).</p>
 *
 * <p><strong>Outputs (8):</strong> {@code [0]=GH_U, [1]=GL_U, [2]=GH_V, [3]=GL_V,
 * [4]=GH_W, [5]=GL_W, [6]=adc_trig (SOCA), [7]=adc_trig2 (SOCB)}.</p>
 *
 * <p>In {@link #SAMPLE_SINGLE_SHUNT_DUAL} mode, {@code adc_trig} and {@code adc_trig2} fire
 * independently at normalized carrier phases {@code phi_s1} and {@code phi_s2} (sampled once per
 * PWM cycle or updated via inputs 4/5) to capture two distinct active space vectors on a single
 * DC-link shunt resistor. In all single-trigger modes ({@code 0..3}), {@code adc_trig2} stays 0.</p>
 */
public final class PwmThreePhaseCalculator extends AbstractControlCalculatable
        implements InitializableAtSimulationStart, PwmCarrierSource {

    public static final int CARRIER_CENTER_ALIGNED = 0;
    public static final int CARRIER_SAWTOOTH = 1;

    public static final int SAMPLE_VALLEY = 0;
    public static final int SAMPLE_PEAK = 1;
    public static final int SAMPLE_VALLEY_AND_PEAK = 2;
    public static final int SAMPLE_CUSTOM = 3;
    /** Dynamic dual-sample-per-period mode driven by inputs {@code phi_s1} and {@code phi_s2}. */
    public static final int SAMPLE_SINGLE_SHUNT_DUAL = 4;

    public static final int UPDATE_NEXT_VALLEY = 0;
    public static final int UPDATE_NEXT_PEAK = 1;
    public static final int UPDATE_VALLEY_AND_PEAK = 2;
    public static final int UPDATE_IMMEDIATE = 3;

    /** Standard compare polarity: {@code highRaw = d > carrier} (Valley = V7 high-side ON, Peak = V0 low-side ON). */
    public static final int COMPARE_ACTIVE_HIGH = 0;
    /** Inverted compare polarity: {@code highRaw = d > (1 - carrier)} (Valley = V0 low-side ON, Peak = V7 high-side ON). */
    public static final int COMPARE_ACTIVE_LOW = 1;

    /** Duty input scaling: normalized {@code [0..1]}. */
    public static final int DUTY_SCALE_NORMALIZED = 0;
    /** Duty input scaling: percentage {@code [0..100%]}. */
    public static final int DUTY_SCALE_PERCENT = 1;

    private static final double EPS = 1e-12;
    private static final double DEFAULT_SAMPLE_PHASE_2 = 0.75;

    private final double fPwmHz;
    private final double periodSec;
    private final int carrierMode;
    private final double deadTimeSec;
    private final int samplePhasePreset;
    private final double customSamplePhase;
    private final double defaultSamplePhase2;
    private final int triggerEveryN;
    private final int dutyUpdateMode;
    private final int comparePolarity;
    private final int dutyScaleMode;

    private final double[] activeDuty = {0.5, 0.5, 0.5};
    private final double[] highWait = new double[3];
    private final double[] lowWait = new double[3];
    private final boolean[] prevHighRaw = new boolean[3];
    private final boolean[] prevLowRaw = new boolean[3];
    private boolean initialized;
    private boolean prevAdcTrigOut;
    private boolean prevAdcTrig2Out;
    private double prevPhase;
    private long prevPeriodIdx;
    private double lastTime;
    private double lastModeSignal;
    private boolean gateOutputsChanged;

    /** Backward-compatible 7-argument constructor defaulting {@code samplePhase2} to {@code 0.75}. */
    public PwmThreePhaseCalculator(final double fPwmHz,
                                   final int carrierMode,
                                   final double deadTimeSec,
                                   final int samplePhasePreset,
                                   final double customSamplePhase,
                                   final int triggerEveryN,
                                   final int dutyUpdateMode) {
        this(fPwmHz, carrierMode, deadTimeSec, samplePhasePreset, customSamplePhase,
                triggerEveryN, dutyUpdateMode, DEFAULT_SAMPLE_PHASE_2);
    }

    /** Backward-compatible 8-argument constructor defaulting {@code comparePolarity} to {@link #COMPARE_ACTIVE_HIGH}. */
    public PwmThreePhaseCalculator(final double fPwmHz,
                                   final int carrierMode,
                                   final double deadTimeSec,
                                   final int samplePhasePreset,
                                   final double customSamplePhase,
                                   final int triggerEveryN,
                                   final int dutyUpdateMode,
                                   final double defaultSamplePhase2) {
        this(fPwmHz, carrierMode, deadTimeSec, samplePhasePreset, customSamplePhase,
                triggerEveryN, dutyUpdateMode, defaultSamplePhase2, COMPARE_ACTIVE_HIGH);
    }

    /** Backward-compatible 9-argument constructor defaulting {@code dutyScaleMode} to {@link #DUTY_SCALE_NORMALIZED}. */
    public PwmThreePhaseCalculator(final double fPwmHz,
                                   final int carrierMode,
                                   final double deadTimeSec,
                                   final int samplePhasePreset,
                                   final double customSamplePhase,
                                   final int triggerEveryN,
                                   final int dutyUpdateMode,
                                   final double defaultSamplePhase2,
                                   final int comparePolarity) {
        this(fPwmHz, carrierMode, deadTimeSec, samplePhasePreset, customSamplePhase,
                triggerEveryN, dutyUpdateMode, defaultSamplePhase2, comparePolarity, DUTY_SCALE_NORMALIZED);
    }

    /** Full constructor supporting single-shunt dual-sample, compare polarity, and duty input scaling. */
    public PwmThreePhaseCalculator(final double fPwmHz,
                                   final int carrierMode,
                                   final double deadTimeSec,
                                   final int samplePhasePreset,
                                   final double customSamplePhase,
                                   final int triggerEveryN,
                                   final int dutyUpdateMode,
                                   final double defaultSamplePhase2,
                                   final int comparePolarity,
                                   final int dutyScaleMode) {
        super(6, 8);
        this.fPwmHz = (Double.isFinite(fPwmHz) && fPwmHz > 0.0) ? fPwmHz : 10_000.0;
        this.periodSec = 1.0 / this.fPwmHz;
        this.carrierMode = carrierMode == CARRIER_SAWTOOTH ? CARRIER_SAWTOOTH : CARRIER_CENTER_ALIGNED;
        this.deadTimeSec = (Double.isFinite(deadTimeSec) && deadTimeSec >= 0.0) ? deadTimeSec : 0.0;
        this.samplePhasePreset = samplePhasePreset;
        this.customSamplePhase = wrap01(Double.isFinite(customSamplePhase) ? customSamplePhase : 0.0);
        this.defaultSamplePhase2 = wrap01(Double.isFinite(defaultSamplePhase2) ? defaultSamplePhase2 : DEFAULT_SAMPLE_PHASE_2);
        this.triggerEveryN = Math.max(1, triggerEveryN);
        this.dutyUpdateMode = dutyUpdateMode;
        this.comparePolarity = comparePolarity == COMPARE_ACTIVE_LOW ? COMPARE_ACTIVE_LOW : COMPARE_ACTIVE_HIGH;
        this.dutyScaleMode = dutyScaleMode == DUTY_SCALE_PERCENT ? DUTY_SCALE_PERCENT : DUTY_SCALE_NORMALIZED;
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        activeDuty[0] = 0.5;
        activeDuty[1] = 0.5;
        activeDuty[2] = 0.5;
        for (int k = 0; k < 3; k++) {
            highWait[k] = 0.0;
            lowWait[k] = 0.0;
            prevHighRaw[k] = false;
            prevLowRaw[k] = false;
        }
        initialized = false;
        prevAdcTrigOut = false;
        prevAdcTrig2Out = false;
        prevPhase = 0.0;
        prevPeriodIdx = 0L;
        lastTime = 0.0;
        lastModeSignal = 0.0;
        gateOutputsChanged = false;
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        final double t = Math.max(0.0, getSimulationTime());
        final double uTotal = t * fPwmHz;
        final long periodIdx = (long) Math.floor(uTotal + EPS);
        final double phase = Math.max(0.0, Math.min(1.0 - EPS, uTotal - periodIdx));

        final boolean crossedValley = !initialized || periodIdx > prevPeriodIdx;
        final boolean crossedPeak = initialized && (
                (periodIdx == prevPeriodIdx && prevPhase < 0.5 - EPS && phase >= 0.5 - EPS)
                || (periodIdx > prevPeriodIdx && (prevPhase < 0.5 - EPS || phase >= 0.5 - EPS)));

        // Shadow-register duty reload timing
        final boolean reloadDuty = switch (dutyUpdateMode) {
            case UPDATE_IMMEDIATE -> true;
            case UPDATE_NEXT_PEAK -> crossedPeak || !initialized;
            case UPDATE_VALLEY_AND_PEAK -> crossedValley || crossedPeak;
            default -> crossedValley; // UPDATE_NEXT_VALLEY
        };
        if (reloadDuty) {
            for (int k = 0; k < 3; k++) {
                final double rawDuty = dutyScaleMode == DUTY_SCALE_PERCENT
                        ? inputOrDefault(k, 50.0) / 100.0
                        : inputOrDefault(k, 0.5);
                activeDuty[k] = clamp01(rawDuty);
            }
        }

        // ADC / control ISR trigger generation (single-shunt dual triggers when enabled)
        final boolean adcTrig;
        final boolean adcTrig2;
        if (samplePhasePreset == SAMPLE_SINGLE_SHUNT_DUAL) {
            final double phi1 = wrap01(inputOrDefault(4, customSamplePhase));
            final double phi2 = wrap01(inputOrDefault(5, defaultSamplePhase2));
            if (!initialized) {
                adcTrig = (phi1 <= EPS) && (periodIdx % triggerEveryN == 0L);
                adcTrig2 = (phi2 <= EPS) && (periodIdx % triggerEveryN == 0L);
            } else {
                final double prevU = prevPeriodIdx + prevPhase;
                final double currU = periodIdx + phase;
                adcTrig = crossedTarget(prevU, currU, phi1, false);
                adcTrig2 = crossedTarget(prevU, currU, phi2, false);
            }
        } else {
            adcTrig = computeAdcTrigger(periodIdx, phase, initialized, prevPeriodIdx, prevPhase);
            adcTrig2 = false;
        }

        // Carrier evaluation
        final double carrier = carrierMode == CARRIER_SAWTOOTH
                ? phase
                : (phase <= 0.5 ? 2.0 * phase : 2.0 * (1.0 - phase));

        final double modeSignal = inputOrDefault(3, 0.0);
        lastModeSignal = modeSignal;
        final boolean allOff = modeSignal <= 0.5;
        final boolean lowOnly = modeSignal > 1.5;
        final double dtStep = initialized ? Math.max(0.0, t - lastTime) : Math.max(0.0, deltaT);

        boolean anyGateChanged = false;
        if (allOff) {
            for (int k = 0; k < 3; k++) {
                if (_outputSignal[2 * k][0] != 0.0 || _outputSignal[2 * k + 1][0] != 0.0) {
                    anyGateChanged = true;
                }
                _outputSignal[2 * k][0] = 0.0;
                _outputSignal[2 * k + 1][0] = 0.0;
                highWait[k] = 0.0;
                lowWait[k] = 0.0;
                prevHighRaw[k] = false;
                prevLowRaw[k] = false;
            }
        } else {
            final double effCarrier = comparePolarity == COMPARE_ACTIVE_LOW ? (1.0 - carrier) : carrier;
            for (int k = 0; k < 3; k++) {
                final boolean highRaw;
                final boolean lowRaw;
                if (lowOnly) {
                    // Static low-side ON (e.g. bootstrap pre-charge / dynamic brake):
                    // high-side drops immediately, low-side waits deadTimeSec if leg was high.
                    highRaw = false;
                    lowRaw = true;
                } else {
                    final double d = activeDuty[k];
                    highRaw = d > effCarrier;
                    lowRaw = !highRaw;
                }

                // Delay 0 -> 1 transitions by deadTimeSec; turn-off is immediate
                final double gh;
                if (highRaw) {
                    if (!prevHighRaw[k]) {
                        highWait[k] = deadTimeSec;
                    } else {
                        highWait[k] = Math.max(0.0, highWait[k] - dtStep);
                    }
                    gh = highWait[k] <= EPS ? 1.0 : 0.0;
                } else {
                    highWait[k] = 0.0;
                    gh = 0.0;
                }

                final double gl;
                if (lowRaw) {
                    if (!prevLowRaw[k]) {
                        lowWait[k] = deadTimeSec;
                    } else {
                        lowWait[k] = Math.max(0.0, lowWait[k] - dtStep);
                    }
                    gl = lowWait[k] <= EPS ? 1.0 : 0.0;
                } else {
                    lowWait[k] = 0.0;
                    gl = 0.0;
                }

                prevHighRaw[k] = highRaw;
                prevLowRaw[k] = lowRaw;
                if (_outputSignal[2 * k][0] != gh || _outputSignal[2 * k + 1][0] != gl) {
                    anyGateChanged = true;
                }
                _outputSignal[2 * k][0] = gh;
                _outputSignal[2 * k + 1][0] = gl;
            }
        }
        gateOutputsChanged = anyGateChanged;

        // Emit one-step trigger pulses. With coarse timesteps every step can contain
        // a carrier crossing; without this shaping adc_trig would stay permanently high
        // and edge-triggered consumers (ADC / NativeC) would fire only once. Note that
        // when dt >= T_sw and every step contains a crossing, pulses necessarily occur
        // every second simulation step for this single boolean trigger wire.
        final boolean adcTrigPulse = adcTrig && !prevAdcTrigOut;
        final boolean adcTrig2Pulse = adcTrig2 && !prevAdcTrig2Out;
        prevAdcTrigOut = adcTrigPulse;
        prevAdcTrig2Out = adcTrig2Pulse;
        _outputSignal[6][0] = adcTrigPulse ? 1.0 : 0.0;
        _outputSignal[7][0] = adcTrig2Pulse ? 1.0 : 0.0;
        prevPhase = phase;
        prevPeriodIdx = periodIdx;
        lastTime = t;
        initialized = true;
    }

    @Override
    public double carrierPhase() {
        return prevPhase;
    }

    @Override
    public long carrierPeriodIndex() {
        return prevPeriodIdx;
    }

    @Override
    public double carrierFrequencyHz() {
        return fPwmHz;
    }

    private boolean computeAdcTrigger(final long periodIdx,
                                      final double phase,
                                      final boolean wasInit,
                                      final long prevIdx,
                                      final double prevPh) {
        if (!wasInit) {
            final double target = samplePhaseTarget();
            return (samplePhasePreset == SAMPLE_VALLEY || samplePhasePreset == SAMPLE_VALLEY_AND_PEAK
                    || (samplePhasePreset == SAMPLE_CUSTOM && target <= EPS))
                    && (periodIdx % triggerEveryN == 0L);
        }
        final double prevU = prevIdx + prevPh;
        final double currU = periodIdx + phase;
        if (samplePhasePreset == SAMPLE_VALLEY_AND_PEAK) {
            return crossedTarget(prevU, currU, 0.0, false) || crossedTarget(prevU, currU, 0.5, false);
        }
        return crossedTarget(prevU, currU, samplePhaseTarget(), false);
    }

    private double samplePhaseTarget() {
        return switch (samplePhasePreset) {
            case SAMPLE_PEAK -> 0.5;
            case SAMPLE_CUSTOM -> customSamplePhase;
            default -> 0.0;
        };
    }

    private boolean crossedTarget(final double prevU,
                                  final double currU,
                                  final double targetPhase,
                                  final boolean ignoreDivider) {
        final long startPeriod = Math.max(0L, (long) Math.floor(prevU) - 1L);
        final long endPeriod = (long) Math.floor(currU) + 1L;
        for (long m = startPeriod; m <= endPeriod; m++) {
            if (!ignoreDivider && (m % triggerEveryN != 0L)) {
                continue;
            }
            final double uTarget = m + targetPhase;
            if (uTarget > prevU + EPS && uTarget <= currU + EPS) {
                return true;
            }
        }
        return false;
    }

    private double inputOrDefault(final int idx, final double def) {
        if (idx >= _inputSignal.length || _inputSignal[idx] == null || _inputSignal[idx].length == 0) {
            return def;
        }
        final double v = _inputSignal[idx][0];
        return Double.isFinite(v) ? v : def;
    }

    private static double clamp01(final double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double wrap01(final double v) {
        double r = v % 1.0;
        if (r < 0.0) {
            r += 1.0;
        }
        return r;
    }

    /** Returns the configured PWM carrier frequency [Hz]. */
    public double getFPwmHz() {
        return fPwmHz;
    }

    /** Returns the PWM carrier switching period {@code 1 / f_pwm} [s]. */
    public double getPeriodSec() {
        return periodSec;
    }

    /** Returns {@code true} while any inverter leg is currently counting down dead-time. */
    public boolean isInDeadTime() {
        for (int k = 0; k < 3; k++) {
            if (highWait[k] > EPS || lowWait[k] > EPS) {
                return true;
            }
        }
        return false;
    }

    /** Returns {@code true} if any of the 6 PWM gate outputs changed on the latest tick. */
    public boolean didGateOutputsChange() {
        return gateOutputsChanged;
    }

    /**
     * Returns {@code true} when a downstream control block updated the PWM enable/mode
     * input (pin 3) after this block evaluated on the current tick, so the next step
     * should advance by fine {@code dt} to apply the mode transition promptly.
     */
    public boolean hasPendingModeChange() {
        if (!initialized) {
            return false;
        }
        final double curr = inputOrDefault(3, 0.0);
        return (curr <= 0.5) != (lastModeSignal <= 0.5)
                || (curr > 1.5) != (lastModeSignal > 1.5);
    }

    /**
     * Computes the earliest upcoming exact event time strictly after {@code currentTime} [s]
     * across both periodic carrier/ADC boundaries and switching/dead-time events.
     *
     * @param currentTime current simulation time [s] (after {@link #calculateYOUT} at this instant)
     * @return next exact event time {@code > currentTime}, or {@link Double#POSITIVE_INFINITY} if none
     */
    public double nextEventTime(final double currentTime) {
        return Math.min(nextPeriodicEventTime(currentTime), nextSwitchingEventTime(currentTime));
    }

    /**
     * Computes the earliest upcoming periodic carrier / ADC-trigger / shadow-reload boundary
     * strictly after {@code currentTime} [s] (valley, peak, custom or dual-shunt sample phases).
     *
     * @param currentTime current simulation time [s]
     * @return next periodic boundary time strictly after {@code currentTime}, or
     *         {@link Double#POSITIVE_INFINITY} if none exists
     */
    public double nextPeriodicEventTime(final double currentTime) {
        if (!Double.isFinite(currentTime)) {
            return Double.POSITIVE_INFINITY;
        }
        final double t = Math.max(0.0, currentTime);
        final double timeEps = Math.max(1e-15, EPS * periodSec);
        double best = Double.POSITIVE_INFINITY;

        final double uNow = t * fPwmHz;
        final long mBase = (long) Math.floor(uNow + EPS);
        final double nextValley = nextCarrierPhaseTime(t, mBase, 0.0, timeEps);
        best = Math.min(best, nextValley);
        if (carrierMode == CARRIER_CENTER_ALIGNED
                || samplePhasePreset == SAMPLE_PEAK
                || samplePhasePreset == SAMPLE_VALLEY_AND_PEAK
                || dutyUpdateMode == UPDATE_NEXT_PEAK
                || dutyUpdateMode == UPDATE_VALLEY_AND_PEAK) {
            best = Math.min(best, nextCarrierPhaseTime(t, mBase, 0.5, timeEps));
        }
        if (samplePhasePreset == SAMPLE_CUSTOM) {
            best = Math.min(best, nextCarrierPhaseTime(t, mBase, customSamplePhase, timeEps));
        } else if (samplePhasePreset == SAMPLE_SINGLE_SHUNT_DUAL) {
            final double phi1 = wrap01(inputOrDefault(4, customSamplePhase));
            final double phi2 = wrap01(inputOrDefault(5, defaultSamplePhase2));
            best = Math.min(best, nextCarrierPhaseTime(t, mBase, phi1, timeEps));
            best = Math.min(best, nextCarrierPhaseTime(t, mBase, phi2, timeEps));
        }
        return best;
    }

    /**
     * Computes the earliest upcoming phase-leg compare crossing or active dead-time
     * expiration strictly after {@code currentTime} [s].
     *
     * <p>Compare crossings are nudged forward by {@code edgeNudge = max(1e-11, 1e-7 * periodSec)}
     * so the stepped time lands strictly past the switching threshold rather than sitting on
     * an ambiguous floating-point tie.</p>
     *
     * @param currentTime current simulation time [s]
     * @return next switching/dead-time event time strictly after {@code currentTime}, or
     *         {@link Double#POSITIVE_INFINITY} if none exists
     */
    public double nextSwitchingEventTime(final double currentTime) {
        if (!Double.isFinite(currentTime)) {
            return Double.POSITIVE_INFINITY;
        }
        final double t = Math.max(0.0, currentTime);
        final double timeEps = Math.max(1e-15, EPS * periodSec);
        double best = Double.POSITIVE_INFINITY;

        // 1. Active dead-time expirations
        for (int k = 0; k < 3; k++) {
            if (highWait[k] > EPS) {
                best = Math.min(best, t + highWait[k]);
            }
            if (lowWait[k] > EPS) {
                best = Math.min(best, t + lowWait[k]);
            }
        }

        // 2. Phase-leg switching compare crossings (only during active complementary PWM)
        final double modeSignal = inputOrDefault(3, 0.0);
        if (initialized && modeSignal > 0.5 && modeSignal <= 1.5) {
            final double uNow = t * fPwmHz;
            final long mBase = (long) Math.floor(uNow + EPS);
            final double edgeNudge = Math.min(Math.max(1e-11, 1e-7 * periodSec), 0.1 * periodSec);
            for (int k = 0; k < 3; k++) {
                final double d = activeDuty[k];
                if (d <= EPS || d >= 1.0 - EPS) {
                    continue;
                }
                final double cCross = comparePolarity == COMPARE_ACTIVE_LOW ? (1.0 - d) : d;
                if (carrierMode == CARRIER_SAWTOOTH) {
                    best = Math.min(best, nextCompareCrossingTime(t, mBase, cCross, edgeNudge, timeEps));
                } else {
                    final double phiRise = 0.5 * cCross;
                    final double phiFall = 1.0 - 0.5 * cCross;
                    best = Math.min(best, nextCompareCrossingTime(t, mBase, phiRise, edgeNudge, timeEps));
                    best = Math.min(best, nextCompareCrossingTime(t, mBase, phiFall, edgeNudge, timeEps));
                }
            }
        }
        return best;
    }

    private double nextCarrierPhaseTime(final double t, final long mBase, final double phi, final double timeEps) {
        final double t0 = (mBase + phi) * periodSec;
        if (t0 > t + timeEps) {
            return t0;
        }
        return (mBase + 1L + phi) * periodSec;
    }

    private double nextCompareCrossingTime(final double t, final long mBase, final double phi,
                                           final double edgeNudge, final double timeEps) {
        final double t0 = (mBase + phi) * periodSec + edgeNudge;
        if (t0 > t + timeEps) {
            return t0;
        }
        return (mBase + 1L + phi) * periodSec + edgeNudge;
    }
}
