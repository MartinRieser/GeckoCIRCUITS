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
 * Asymmetric slew-rate / ramp limiter ({@code CTRL_RAMP_LIMIT}, type {@code 1064})
 * for smooth speed, torque, or V/f motor reference trajectories without Script blocks.
 */
public final class RampLimiterCalculator extends AbstractControlCalculatable implements InitializableAtSimulationStart {

    private static final double DEFAULT_RATE = 1000.0;
    private static final double MIN_RATE = 1.0e-9;

    private final double riseRate;
    private final double fallRate;
    private final double initialValue;
    private double state;

    public RampLimiterCalculator() {
        this(DEFAULT_RATE, 0.0, 0.0);
    }

    /**
     * Creates a ramp / slew-rate limiter.
     *
     * @param riseRate maximum positive slope [units/s]
     * @param fallRate maximum negative slope magnitude [units/s] ({@code <= 0} mirrors {@code riseRate})
     * @param initialValue starting output value at {@code t = 0}
     */
    public RampLimiterCalculator(final double riseRate, final double fallRate, final double initialValue) {
        super(1, 1);
        this.riseRate = (Double.isFinite(riseRate) && riseRate > 0.0) ? Math.max(MIN_RATE, riseRate) : DEFAULT_RATE;
        this.fallRate = (Double.isFinite(fallRate) && fallRate > 0.0) ? Math.max(MIN_RATE, fallRate) : this.riseRate;
        this.initialValue = Double.isFinite(initialValue) ? initialValue : 0.0;
        this.state = this.initialValue;
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        state = initialValue;
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        final double target = _inputSignal[0][0];
        if (!Double.isFinite(target) || deltaT <= 0.0) {
            _outputSignal[0][0] = state;
            return;
        }
        final double diff = target - state;
        final double maxUp = riseRate * deltaT;
        final double maxDown = -fallRate * deltaT;
        if (diff > maxUp) {
            state += maxUp;
        } else if (diff < maxDown) {
            state += maxDown;
        } else {
            state = target;
        }
        _outputSignal[0][0] = state;
    }
}
