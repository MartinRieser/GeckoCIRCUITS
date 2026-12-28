/*
 * gecko_c_block.h test fixture: default doubles the first input into the first
 * output (scale=2, bias=0), counts steps in a second output (yOUT[1] if
 * present), and exposes runtime parameters "scale" and "bias" through
 * gecko_param_set(). gecko_init() snapshots "scale" so tests can verify that
 * overrides are applied before initialization. Built at test time into a host
 * shared library.
 */
#include <math.h>
#include <string.h>

static long stepCount = 0;
static double scale = 2.0;
static double bias = 0.0;
static double scaleAfterInit = 2.0;

void gecko_init(void) {
    stepCount = 0;
    scaleAfterInit = scale;
}

int gecko_param_count(void) {
    return 2;
}

const char* gecko_param_name(int index) {
    switch (index) {
        case 0: return "scale";
        case 1: return "bias";
        default: return NULL;
    }
}

int gecko_param_set(const char* name, double value) {
    if (name == NULL) {
        return 0;
    }
    if (strcmp(name, "scale") == 0) {
        scale = value;
        return 1;
    }
    if (strcmp(name, "bias") == 0) {
        if (value < -1000.0) {
            return -1;
        }
        bias = value;
        return 1;
    }
    return 0;
}

void gecko_step(const double* xIN, int n_in,
                double* yOUT, int n_out,
                double t, double dt) {
    (void) dt;
    if (n_out > 0) {
        yOUT[0] = (n_in > 0) ? scaleAfterInit * xIN[0] + bias : 0.0;
    }
    if (n_out > 1) {
        stepCount += 1;
        yOUT[1] = (double) stepCount;
    }
}

void gecko_deinit(void) {
    stepCount = 0;
}
