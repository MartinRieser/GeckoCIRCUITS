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
package gecko.core.machine;

/**
 * Common interface for MNA-coupled electric machine models stepped alongside the
 * electrical solver in {@code HeadlessSimulationEngine}.
 */
public interface ElectricalMachineModel {

    /** Component display name on the schematic (e.g. {@code PMSM.1}). */
    String getName();

    /** Number of stator phase branches (3 for three-phase AC machines). */
    int getPhaseCount();

    /**
     * Total number of MNA-coupled winding branches (3 for PMSM; 4 for 5-terminal
     * wound-rotor synchronous machines where branch 3 is the rotor field winding).
     *
     * @return number of coupled MNA winding branches
     */
    default int getBranchCount() {
        return getPhaseCount();
    }

    /** Constant base phase inductance [H] stamped into the MNA matrix. */
    double getBaseInductance();

    /** Effective stator phase resistance [Ohm] at the current stator temperature. */
    double getStatorResistance();

    /**
     * Effective resistance [Ohm] of the given MNA-coupled branch at its operating temperature.
     *
     * @param branchIndex zero-based branch index ({@code 0..2} stator phases, {@code 3} rotor field)
     * @return effective branch resistance [Ohm]
     */
    default double getBranchResistance(final int branchIndex) {
        return getStatorResistance();
    }

    /**
     * Computes companion back-EMF / saliency / saturation voltage sources
     * {@code e[0..phases-1]} [V] for the current MNA iteration without mutating
     * committed history state.
     */
    double[] computeCompanionEmf(double[] phaseCurrents, double dt, double time);

    /**
     * Predicts the initial companion EMF vector for the next time step immediately
     * after {@link #commitStep}. Models with salient/saturated inductive residual
     * voltages may carry forward their committed residual {@code d(psi_res)/dt}
     * to start the next step's fixed-point solve close to the converged solution.
     *
     * <p><strong>Buffer aliasing:</strong> implementations may return a reused internal
     * array buffer whose contents are overwritten on subsequent calls to
     * {@link #computeCompanionEmf} or {@code predictNextCompanionEmf}.</p>
     *
     * @param lastCurrents converged branch currents [A] from the just-committed step
     * @param dt integration step width [s]
     * @param nextTime simulation time of the upcoming step [s]
     * @return companion EMF vector [V] (may alias an internal scratch buffer)
     */
    default double[] predictNextCompanionEmf(double[] lastCurrents, double dt, double nextTime) {
        return computeCompanionEmf(lastCurrents, dt, nextTime);
    }

    /**
     * Commits the converged electrical state and advances the mechanical shaft by {@code dt}.
     */
    void commitStep(double[] phaseCurrents,
                    double[] phaseVoltages,
                    double dt,
                    double time,
                    double externalLoadSignal,
                    double externalLockSignal);

    /** Updates stator and rotor temperatures [°C] for temperature-dependent scaling. */
    void setTemperatures(double statorTempC, double rotorTempC);

    /** Returns the named telemetry signal value (e.g. {@code omega_m}, {@code Te}, {@code iq}). */
    double getSignalValue(String signalKey);

    /** Returns all supported telemetry signal keys for this machine. */
    String[] getSupportedSignalKeys();

    /** Captures a rollback snapshot for adaptive timestep rejection. */
    Object captureSnapshot();

    /** Restores a snapshot returned by {@link #captureSnapshot()}. */
    void restoreSnapshot(Object snapshot);
}
