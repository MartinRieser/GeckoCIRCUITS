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

import java.util.Random;

/**
 * Realistic ADC & analog current/voltage sensor front-end ({@code CTRL_ADC_SENSOR}, type 1060).
 *
 * <p>Models an optional first-order RC anti-aliasing low-pass filter, triggered
 * sample-and-hold, gain error, DC offset, Gaussian measurement noise, clamping,
 * and finite-bit quantization (outputting either engineering units or raw unsigned
 * ADC counts {@code 0..(2^N - 1)}).</p>
 *
 * <p><strong>Inputs (2):</strong> {@code [0]=signal_in, [1]=adc_trig}.</p>
 * <p><strong>Outputs (1):</strong> {@code [0]=sampled_out}.</p>
 */
public final class AdcSensorCalculator extends AbstractControlCalculatable
        implements InitializableAtSimulationStart {

    public static final int OUTPUT_ENGINEERING = 0;
    public static final int OUTPUT_COUNTS = 1;

    private final int bitDepth;
    private final int outputMode;
    private final double fullScaleMin;
    private final double fullScaleMax;
    private final double offset;
    private final double gainError;
    private final double noiseStdDev;
    private final double rcFilterHz;
    private final boolean sampleOnTrigger;
    private final long seed;

    private double filtered;
    private double heldOutput;
    private boolean prevTrig;
    private boolean hasSampled;
    private Random rng;

    public AdcSensorCalculator(final int bitDepth,
                               final int outputMode,
                               final double fullScaleMin,
                               final double fullScaleMax,
                               final double offset,
                               final double gainError,
                               final double noiseStdDev,
                               final double rcFilterHz,
                               final boolean sampleOnTrigger,
                               final long seed) {
        super(2, 1);
        this.bitDepth = Math.max(0, Math.min(24, bitDepth));
        this.outputMode = outputMode == OUTPUT_COUNTS ? OUTPUT_COUNTS : OUTPUT_ENGINEERING;
        this.fullScaleMin = fullScaleMin;
        this.fullScaleMax = fullScaleMax > fullScaleMin ? fullScaleMax : fullScaleMin + 1.0;
        this.offset = Double.isFinite(offset) ? offset : 0.0;
        this.gainError = Double.isFinite(gainError) ? gainError : 0.0;
        this.noiseStdDev = (Double.isFinite(noiseStdDev) && noiseStdDev > 0.0) ? noiseStdDev : 0.0;
        this.rcFilterHz = (Double.isFinite(rcFilterHz) && rcFilterHz > 0.0) ? rcFilterHz : 0.0;
        this.sampleOnTrigger = sampleOnTrigger;
        this.seed = seed;
        this.rng = new Random(seed);
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        filtered = 0.0;
        heldOutput = 0.0;
        prevTrig = false;
        hasSampled = false;
        rng = new Random(seed);
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        final double raw = inputOrDefault(0, 0.0);
        final boolean trig = inputOrDefault(1, 0.0) > 0.5;
        final boolean risingEdge = trig && !prevTrig;
        prevTrig = trig;

        // First-order RC anti-aliasing filter updated every step
        if (rcFilterHz > 0.0 && deltaT > 0.0) {
            final double omegaC = 2.0 * Math.PI * rcFilterHz;
            final double alpha = (omegaC * deltaT) / (1.0 + omegaC * deltaT);
            filtered = hasSampled ? filtered + alpha * (raw - filtered) : raw;
        } else {
            filtered = raw;
        }

        if (!sampleOnTrigger || risingEdge || !hasSampled) {
            double val = filtered * (1.0 + gainError) + offset;
            if (noiseStdDev > 0.0) {
                val += rng.nextGaussian() * noiseStdDev;
            }
            val = Math.max(fullScaleMin, Math.min(fullScaleMax, val));

            if (bitDepth > 0) {
                final double maxCode = (1L << bitDepth) - 1L;
                final double norm = (val - fullScaleMin) / (fullScaleMax - fullScaleMin);
                final double code = Math.rint(Math.max(0.0, Math.min(1.0, norm)) * maxCode);
                if (outputMode == OUTPUT_COUNTS) {
                    heldOutput = code;
                } else {
                    heldOutput = fullScaleMin + (code / maxCode) * (fullScaleMax - fullScaleMin);
                }
            } else {
                if (outputMode == OUTPUT_COUNTS) {
                    heldOutput = (val - fullScaleMin) / (fullScaleMax - fullScaleMin);
                } else {
                    heldOutput = val;
                }
            }
            hasSampled = true;
        }

        _outputSignal[0][0] = heldOutput;
    }

    private double inputOrDefault(final int idx, final double def) {
        if (idx >= _inputSignal.length || _inputSignal[idx] == null || _inputSignal[idx].length == 0) {
            return def;
        }
        final double v = _inputSignal[idx][0];
        return Double.isFinite(v) ? v : def;
    }
}
