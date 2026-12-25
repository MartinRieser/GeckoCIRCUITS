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
 * Rotor position and speed sensor block ({@code CTRL_ENCODER}, type 1061).
 *
 * <p>Uses an <strong>analytical exact unwrapped counter</strong> derived directly
 * from continuous mechanical shaft angle {@code theta_m}, so latched {@code count},
 * {@code theta_meas}, and {@code omega_meas} never miss pulses even at high RPM
 * and coarse timesteps (e.g. {@code dt = 50 us} with {@code CTRL_INV_AVG}).</p>
 *
 * <p><strong>Inputs (2):</strong> {@code [0]=theta_m} [rad] (optional if name-coupled),
 * {@code [1]=adc_trig}.</p>
 *
 * <p><strong>Outputs (6):</strong> {@code [0]=A/Hu/sin, [1]=B/Hv/cos, [2]=Z/Hw/0,
 * [3]=count/sector, [4]=theta_meas [rad], [5]=omega_meas [rad/s]}.</p>
 */
public final class EncoderCalculator extends AbstractControlCalculatable
        implements InitializableAtSimulationStart {

    public static final int MODE_INCREMENTAL_ABZ = 0;
    public static final int MODE_HALL_120 = 1;
    public static final int MODE_ABSOLUTE = 2;
    public static final int MODE_RESOLVER = 3;
    public static final int MODE_IDEAL = 4;
    public static final int MODE_SENSORLESS = 5;

    public static final int SPEED_M_METHOD = 0;
    public static final int SPEED_T_METHOD = 1;
    public static final int SPEED_MT_HYBRID = 2;

    public static final int FAULT_NONE = 0;
    public static final int FAULT_OPEN_CHANNEL_A = 1;
    public static final int FAULT_STUCK_OUTPUTS = 2;
    public static final int FAULT_MISSED_PULSE = 3;

    private static final double TWO_PI = 2.0 * Math.PI;
    private static final double SECTOR_60 = Math.PI / 3.0;

    private final int sensorMode;
    private final int ppr;
    private final int quadratureMode;
    private final int countsPerRev;
    private final double stepRad;
    private final int polePairs;
    private final double indexOffsetRad;
    private final double alignOffsetRad;
    private final int speedMethod;
    private final int absBitDepth;
    private final double noiseStdDev;
    private final int faultMode;
    private final boolean latchOnTrigger;
    private final boolean requireZHome;

    private boolean initialized;
    private boolean useCoupledShaft;
    private double coupledThetaM;
    private double coupledOmegaM;
    private boolean prevTrig;
    private long prevExactCount;
    private long prevRevIdx;
    private long missedCountOffset;
    private boolean zHomed;
    private boolean nyquistExceeded;

    // M/T speed estimator state
    private double lastLatchTime;
    private long lastLatchCount;
    private double lastEdgeTime;
    private long lastEdgeCount;
    private double lastEdgePeriodSpeed;
    private double latchedOut3;
    private double latchedOut4;
    private double latchedOut5;
    private double prevThetaM;
    private double prevTime;
    private Random rng = new Random(1337L);

    public EncoderCalculator(final int sensorMode,
                             final int ppr,
                             final int quadratureMode,
                             final int polePairs,
                             final double indexOffsetRad,
                             final double alignOffsetRad,
                             final int speedMethod,
                             final int absBitDepth,
                             final double noiseStdDev,
                             final int faultMode,
                             final boolean latchOnTrigger,
                             final boolean requireZHome) {
        super(2, 6);
        this.sensorMode = sensorMode;
        this.ppr = Math.max(1, ppr);
        this.quadratureMode = (quadratureMode == 1 || quadratureMode == 2) ? quadratureMode : 4;
        this.countsPerRev = this.ppr * this.quadratureMode;
        this.stepRad = TWO_PI / this.countsPerRev;
        this.polePairs = Math.max(1, polePairs);
        this.indexOffsetRad = Double.isFinite(indexOffsetRad) ? indexOffsetRad : 0.0;
        this.alignOffsetRad = Double.isFinite(alignOffsetRad) ? alignOffsetRad : 0.0;
        this.speedMethod = speedMethod;
        this.absBitDepth = Math.max(4, Math.min(24, absBitDepth));
        this.noiseStdDev = (Double.isFinite(noiseStdDev) && noiseStdDev > 0.0) ? noiseStdDev : 0.0;
        this.faultMode = faultMode;
        this.latchOnTrigger = latchOnTrigger;
        this.requireZHome = requireZHome;
    }

    /** Pushes the shaft angle/speed directly from a name-coupled {@code MachineRuntime}. */
    public void setCoupledShaftState(final double thetaM, final double omegaM) {
        this.useCoupledShaft = true;
        this.coupledThetaM = thetaM;
        this.coupledOmegaM = omegaM;
    }

    /** Returns {@code true} if the shaft speed exceeded the quadrature Nyquist limit during the run. */
    public boolean isNyquistExceeded() {
        return nyquistExceeded;
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        initialized = false;
        prevTrig = false;
        prevExactCount = 0L;
        prevRevIdx = 0L;
        missedCountOffset = 0L;
        zHomed = !requireZHome;
        nyquistExceeded = false;
        lastLatchTime = 0.0;
        lastLatchCount = 0L;
        lastEdgeTime = 0.0;
        lastEdgeCount = 0L;
        lastEdgePeriodSpeed = 0.0;
        latchedOut3 = 0.0;
        latchedOut4 = 0.0;
        latchedOut5 = 0.0;
        prevThetaM = 0.0;
        prevTime = 0.0;
        rng = new Random(1337L);
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        if (sensorMode == MODE_SENSORLESS) {
            for (int k = 0; k < 6; k++) {
                _outputSignal[k][0] = 0.0;
            }
            return;
        }
        if (initialized && faultMode == FAULT_STUCK_OUTPUTS) {
            return;
        }

        final double t = getSimulationTime();
        final double thetaM = useCoupledShaft ? coupledThetaM : inputOrDefault(0, 0.0);
        final double thetaAligned = thetaM + alignOffsetRad;
        final double omegaTrue = useCoupledShaft
                ? coupledOmegaM
                : (initialized && t > prevTime ? (thetaM - prevThetaM) / (t - prevTime) : 0.0);

        final boolean trig = inputOrDefault(1, 0.0) > 0.5;
        final boolean risingEdge = trig && !prevTrig;
        prevTrig = trig;

        // Exact analytical unwrapped count (never misses pulses even at coarse dt)
        final long exactCount = (long) Math.floor(thetaAligned / stepRad + 1e-12);
        final long revIdx = (long) Math.floor((thetaM - indexOffsetRad) / TWO_PI + 1e-12);

        if (!initialized) {
            prevExactCount = exactCount;
            prevRevIdx = revIdx;
            lastLatchCount = exactCount;
            lastLatchTime = t;
            lastEdgeCount = exactCount;
            lastEdgeTime = t;
        }

        final long dCount = exactCount - prevExactCount;
        if (Math.abs(dCount) > 1L) {
            nyquistExceeded = true;
        }
        final boolean crossedZ = initialized && revIdx != prevRevIdx;
        if (crossedZ) {
            zHomed = true;
        }
        if (dCount != 0L && faultMode == FAULT_MISSED_PULSE) {
            final long stepDir = dCount > 0L ? 1L : -1L;
            final long absBefore = Math.abs(prevExactCount);
            final long absAfter = Math.abs(exactCount);
            if (absAfter / 10L != absBefore / 10L) {
                missedCountOffset -= stepDir;
            }
        }
        final long reportedCount = exactCount + missedCountOffset;

        // Track exact interpolated last edge timestamp for T and M/T speed estimation
        if (dCount != 0L && t > lastEdgeTime) {
            final double dtStep = t - prevTime;
            final double edgeBoundary = dCount > 0L
                    ? exactCount * stepRad
                    : (exactCount + 1L) * stepRad;
            final double denom = thetaAligned - (prevThetaM + alignOffsetRad);
            final double frac = Math.abs(denom) > 1e-15
                    ? Math.max(0.0, Math.min(1.0, (edgeBoundary - (prevThetaM + alignOffsetRad)) / denom))
                    : 1.0;
            final double tEdge = (dtStep > 0.0) ? (prevTime + frac * dtStep) : t;
            final double dtEdges = tEdge - lastEdgeTime;
            if (dtEdges > 1e-12) {
                lastEdgePeriodSpeed = ((reportedCount - lastEdgeCount) * stepRad) / dtEdges;
                lastEdgeTime = tEdge;
                lastEdgeCount = reportedCount;
            }
        }

        // Compute raw A/B/Z (or Hall / Resolver) instantaneous outputs
        switch (sensorMode) {
            case MODE_HALL_120 -> {
                final double thetaE = wrapTwoPi(thetaAligned * polePairs);
                final int sector = (int) Math.floor(thetaE / SECTOR_60) % 6;
                final double hu = (sector == 0 || sector == 1 || sector == 2) ? 1.0 : 0.0;
                final double hv = (sector == 2 || sector == 3 || sector == 4) ? 1.0 : 0.0;
                final double hw = (sector == 4 || sector == 5 || sector == 0) ? 1.0 : 0.0;
                _outputSignal[0][0] = faultMode == FAULT_OPEN_CHANNEL_A ? 0.0 : hu;
                _outputSignal[1][0] = hv;
                _outputSignal[2][0] = hw;
            }
            case MODE_RESOLVER -> {
                final double thetaE = thetaAligned * polePairs;
                _outputSignal[0][0] = faultMode == FAULT_OPEN_CHANNEL_A ? 0.0 : Math.sin(thetaE);
                _outputSignal[1][0] = Math.cos(thetaE);
                _outputSignal[2][0] = 0.0;
            }
            case MODE_ABSOLUTE, MODE_IDEAL -> {
                _outputSignal[0][0] = 0.0;
                _outputSignal[1][0] = 0.0;
                _outputSignal[2][0] = crossedZ ? 1.0 : 0.0;
            }
            default -> {
                // MODE_INCREMENTAL_ABZ: 2-bit Gray code sequence 00 -> 10 -> 11 -> 01
                final int quadState = Math.floorMod((int) (exactCount % 4L), 4);
                final double a = (quadState == 1 || quadState == 2) ? 1.0 : 0.0;
                final double b = (quadState == 2 || quadState == 3) ? 1.0 : 0.0;
                _outputSignal[0][0] = faultMode == FAULT_OPEN_CHANNEL_A ? 0.0 : a;
                _outputSignal[1][0] = b;
                _outputSignal[2][0] = crossedZ ? 1.0 : 0.0;
            }
        }

        // Latch count / angle / speed on adc_trig rising edge (or continuously)
        if (!latchOnTrigger || risingEdge || !initialized) {
            final double dtLatch = t - lastLatchTime;
            // Decay T-method speed upper bound when no new edge has arrived (e.g. rotor lock/stall)
            double tSpeed = lastEdgePeriodSpeed;
            final double dtSinceEdge = t - lastEdgeTime;
            if (tSpeed != 0.0 && dtSinceEdge > 1e-12) {
                final double maxPossible = stepRad / dtSinceEdge;
                if (maxPossible < Math.abs(tSpeed)) {
                    tSpeed = (dtSinceEdge > 0.05) ? 0.0 : Math.copySign(maxPossible, tSpeed);
                }
            }
            final double omegaM;
            if (sensorMode == MODE_IDEAL || sensorMode == MODE_RESOLVER) {
                omegaM = omegaTrue;
            } else if (speedMethod == SPEED_T_METHOD) {
                omegaM = tSpeed;
            } else if (speedMethod == SPEED_M_METHOD) {
                omegaM = dtLatch > 1e-12
                        ? ((reportedCount - lastLatchCount) * stepRad) / dtLatch
                        : 0.0;
            } else {
                // M/T hybrid: use M-method when >= 2 counts in window, else decayed T-method
                final long countsInWindow = reportedCount - lastLatchCount;
                if (dtLatch > 1e-12 && Math.abs(countsInWindow) >= 2L) {
                    omegaM = (countsInWindow * stepRad) / dtLatch;
                } else {
                    omegaM = tSpeed;
                }
            }

            final double noise = noiseStdDev > 0.0 ? rng.nextGaussian() * noiseStdDev : 0.0;
            switch (sensorMode) {
                case MODE_HALL_120 -> {
                    final double thetaE = wrapTwoPi(thetaAligned * polePairs);
                    final int sector = (int) Math.floor(thetaE / SECTOR_60) % 6;
                    latchedOut3 = sector;
                    latchedOut4 = (sector + 0.5) * SECTOR_60 / polePairs;
                    latchedOut5 = omegaM;
                }
                case MODE_ABSOLUTE -> {
                    final double levels = (1L << absBitDepth);
                    final double absStep = TWO_PI / levels;
                    final long code = Math.floorMod((long) Math.floor(thetaAligned / absStep), (long) levels);
                    latchedOut3 = code;
                    latchedOut4 = code * absStep + noise;
                    latchedOut5 = omegaTrue;
                }
                case MODE_IDEAL -> {
                    latchedOut3 = reportedCount;
                    latchedOut4 = thetaAligned + noise;
                    latchedOut5 = omegaTrue;
                }
                case MODE_RESOLVER -> {
                    latchedOut3 = 0.0;
                    latchedOut4 = thetaAligned + noise;
                    latchedOut5 = omegaTrue;
                }
                default -> {
                    latchedOut3 = reportedCount;
                    latchedOut4 = zHomed ? (reportedCount * stepRad + noise) : 0.0;
                    latchedOut5 = omegaM;
                }
            }

            lastLatchCount = reportedCount;
            lastLatchTime = t;
        }

        _outputSignal[3][0] = latchedOut3;
        _outputSignal[4][0] = latchedOut4;
        _outputSignal[5][0] = latchedOut5;

        prevExactCount = exactCount;
        prevRevIdx = revIdx;
        prevThetaM = thetaM;
        prevTime = t;
        initialized = true;
    }

    private double inputOrDefault(final int idx, final double def) {
        if (idx >= _inputSignal.length || _inputSignal[idx] == null || _inputSignal[idx].length == 0) {
            return def;
        }
        final double v = _inputSignal[idx][0];
        return Double.isFinite(v) ? v : def;
    }

    private static double wrapTwoPi(final double angle) {
        double r = angle % TWO_PI;
        if (r < 0.0) {
            r += TWO_PI;
        }
        return r;
    }
}
