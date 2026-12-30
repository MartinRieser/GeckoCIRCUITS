/*
 * pmsm_foc.c — Dual-rate C99 PMSM Field-Oriented Control reference firmware
 * for GeckoCIRCUITS NativeC blocks (typ 88) using gecko_c_block.h.
 *
 * Input signals xIN[]:
 *   0: ia          [A]   measured phase A current
 *   1: ib          [A]   measured phase B current
 *   2: ic          [A]   measured phase C current
 *   3: v_dc        [V]   measured DC-link voltage
 *   4: n_ref       [rpm] speed reference
 *   5: theta_m     [rad] encoder mechanical angle (used when sensorless == 0)
 *   6: omega_m     [rad/s] encoder mechanical speed (used when sensorless == 0)
 *   7: mode        [0/1] 0 = Sensored (encoder), 1 = Sensorless (BEMF observer)
 *   8: adc_trig    [0/1] optional external PWM-synced trigger pin (last input)
 *
 * Output signals yOUT[]:
 *   0: d_u         [0..1] phase U duty cycle
 *   1: d_v         [0..1] phase V duty cycle
 *   2: d_w         [0..1] phase W duty cycle
 *   3: theta_e_est [rad]  active electrical angle used by FOC
 *   4: iq_ref      [A]    q-axis current command from gecko_slow_step()
 *   5: slow_calls  [#]    cumulative gecko_slow_step() invocation count
 *   6: fast_calls  [#]    cumulative gecko_step() invocation count
 */

#include <math.h>
#include "gecko_c_block.h"

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

#define SQRT3       1.7320508075688772
#define INV_SQRT3   0.5773502691896258
#define TWO_PI      (2.0 * M_PI)

/* Default 2.2 kW SPMSM motor parameters (matched to SIL integration tests) */
static const double POLE_PAIRS = 4.0;
static const double RS         = 0.5;
static const double LD         = 0.002;
static const double LQ         = 0.002;
static const double PSI_M      = 0.15;

/* Controller gains */
static const double KP_SPEED = 0.08;
static const double KI_SPEED = 1.6;
static const double IQ_MAX   = 25.0;

static const double KP_CURR  = 4.0;
static const double KI_CURR  = 400.0;

/* Persistent controller state (reset cleanly by gecko_init()) */
static double s_int_speed;
static double s_iq_ref;
static double s_int_d;
static double s_int_q;

/* Sensorless flux / BEMF observer state */
static double s_psi_s_alpha;
static double s_psi_s_beta;
static double s_est_theta_e;
static double s_est_omega_e;
static double s_obs_int;

/* Telemetry counters */
static double s_slow_calls;
static double s_fast_calls;

static double clamp(double v, double lo, double hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

static double wrap_pi(double a) {
    while (a > M_PI)  a -= TWO_PI;
    while (a < -M_PI) a += TWO_PI;
    return a;
}

GECKO_EXPORT void gecko_init(void) {
    s_int_speed   = 0.0;
    s_iq_ref      = 0.0;
    s_int_d       = 0.0;
    s_int_q       = 0.0;
    s_psi_s_alpha = PSI_M;
    s_psi_s_beta  = 0.0;
    s_est_theta_e = 0.0;
    s_est_omega_e = 0.0;
    s_obs_int     = 0.0;
    s_slow_calls  = 0.0;
    s_fast_calls  = 0.0;
}

/* Slow outer speed loop (runs BEFORE gecko_step on shared ticks). */
GECKO_EXPORT void gecko_slow_step(const double* xIN, int n_in,
                                  double* yOUT, int n_out,
                                  double t, double dt_slow) {
    (void)t;
    if (n_in < 7 || dt_slow <= 0.0) {
        return;
    }
    double n_ref_rpm   = xIN[4];
    double w_ref_mech  = n_ref_rpm * TWO_PI / 60.0;
    double sensorless  = (n_in >= 8 && xIN[7] > 0.5) ? 1.0 : 0.0;
    double w_meas_mech = sensorless > 0.5 ? (s_est_omega_e / POLE_PAIRS) : xIN[6];

    double err = w_ref_mech - w_meas_mech;
    double i_next = clamp(s_int_speed + KI_SPEED * err * dt_slow, -IQ_MAX, IQ_MAX);
    double iq_cmd = KP_SPEED * err + i_next;
    if (iq_cmd > IQ_MAX) {
        iq_cmd = IQ_MAX;
    } else if (iq_cmd < -IQ_MAX) {
        iq_cmd = -IQ_MAX;
    } else {
        s_int_speed = i_next;
    }
    s_iq_ref = iq_cmd;
    s_slow_calls += 1.0;

    if (n_out > 4) yOUT[4] = s_iq_ref;
    if (n_out > 5) yOUT[5] = s_slow_calls;
}

/* Fast inner current FOC + SVPWM duty generation. */
GECKO_EXPORT void gecko_step(const double* xIN, int n_in,
                             double* yOUT, int n_out,
                             double t, double dt) {
    (void)t;
    if (n_in < 7 || n_out < 3) {
        return;
    }
    double ia         = xIN[0];
    double ib         = xIN[1];
    double ic         = xIN[2];
    double v_dc       = xIN[3] > 1.0 ? xIN[3] : 1.0;
    double theta_m    = xIN[5];
    double omega_m    = xIN[6];
    double sensorless = (n_in >= 8 && xIN[7] > 0.5) ? 1.0 : 0.0;

    /* Clarke transform (amplitude-invariant) */
    double i_alpha = (2.0 / 3.0) * (ia - 0.5 * ib - 0.5 * ic);
    double i_beta  = INV_SQRT3 * (ib - ic);

    /* Active rotor electrical angle & speed */
    double theta_e = sensorless > 0.5 ? s_est_theta_e : (theta_m * POLE_PAIRS);
    double omega_e = sensorless > 0.5 ? s_est_omega_e : (omega_m * POLE_PAIRS);

    /* Park transform */
    double ct = cos(theta_e);
    double st = sin(theta_e);
    double id =  i_alpha * ct + i_beta * st;
    double iq = -i_alpha * st + i_beta * ct;

    /* Current PI controllers with feedforward decoupling & voltage circle clamp */
    double v_max = v_dc * INV_SQRT3;
    double err_d = 0.0 - id;
    double err_q = s_iq_ref - iq;

    double id_int_next = clamp(s_int_d + KI_CURR * err_d * dt, -v_max, v_max);
    double iq_int_next = clamp(s_int_q + KI_CURR * err_q * dt, -v_max, v_max);

    double vd = KP_CURR * err_d + id_int_next - omega_e * LQ * iq;
    double vq = KP_CURR * err_q + iq_int_next + omega_e * (LD * id + PSI_M);

    double v_mag = sqrt(vd * vd + vq * vq);
    if (v_mag > v_max && v_mag > 1e-9) {
        double scale = v_max / v_mag;
        vd *= scale;
        vq *= scale;
    } else {
        s_int_d = id_int_next;
        s_int_q = iq_int_next;
    }

    /* Inverse Park transform */
    double v_alpha = vd * ct - vq * st;
    double v_beta  = vd * st + vq * ct;

    /* Update sensorless active-flux PLL observer using applied voltages */
    if (sensorless > 0.5 && dt > 0.0) {
        double e_alpha = v_alpha - RS * i_alpha;
        double e_beta  = v_beta  - RS * i_beta;
        /* Leaky integration avoids pure-integrator DC drift */
        const double wc_leak = 15.0;
        s_psi_s_alpha += (e_alpha - wc_leak * (s_psi_s_alpha - LD * i_alpha)) * dt;
        s_psi_s_beta  += (e_beta  - wc_leak * (s_psi_s_beta  - LD * i_beta))  * dt;

        double psi_r_alpha = s_psi_s_alpha - LD * i_alpha;
        double psi_r_beta  = s_psi_s_beta  - LD * i_beta;
        double psi_mag = sqrt(psi_r_alpha * psi_r_alpha + psi_r_beta * psi_r_beta);
        if (psi_mag > 0.01 * PSI_M) {
            double theta_flux = atan2(psi_r_beta, psi_r_alpha);
            double ang_err = wrap_pi(theta_flux - s_est_theta_e);
            s_obs_int += 8000.0 * ang_err * dt;
            s_est_omega_e = 250.0 * ang_err + s_obs_int;
        } else {
            /* Open-loop gentle ramp at zero speed */
            s_est_omega_e = 20.0;
        }
        s_est_theta_e = wrap_pi(s_est_theta_e + s_est_omega_e * dt);
    }

    /* Inverse Clarke + min-max zero-sequence injection (equivalent to SVPWM) */
    double va = v_alpha;
    double vb = -0.5 * v_alpha + 0.5 * SQRT3 * v_beta;
    double vc = -0.5 * v_alpha - 0.5 * SQRT3 * v_beta;

    double v_hi = va;
    if (vb > v_hi) v_hi = vb;
    if (vc > v_hi) v_hi = vc;
    double v_lo = va;
    if (vb < v_lo) v_lo = vb;
    if (vc < v_lo) v_lo = vc;
    double v_cm = -0.5 * (v_hi + v_lo);

    yOUT[0] = clamp(0.5 + (va + v_cm) / v_dc, 0.0, 1.0);
    yOUT[1] = clamp(0.5 + (vb + v_cm) / v_dc, 0.0, 1.0);
    yOUT[2] = clamp(0.5 + (vc + v_cm) / v_dc, 0.0, 1.0);

    s_fast_calls += 1.0;
    if (n_out > 3) yOUT[3] = theta_e;
    if (n_out > 4) yOUT[4] = s_iq_ref;
    if (n_out > 5) yOUT[5] = s_slow_calls;
    if (n_out > 6) yOUT[6] = s_fast_calls;
}

GECKO_EXPORT void gecko_deinit(void) {
    /* Nothing dynamically allocated. */
}
