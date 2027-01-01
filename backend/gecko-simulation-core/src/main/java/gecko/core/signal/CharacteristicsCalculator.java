/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.signal;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import gecko.core.datacontainer.AbstractDataContainer;
import gecko.core.GeckoInvalidArgumentException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Calculates characteristic values of signal data for power electronics analysis.
 *
 * <p>Computes RMS, THD, average, min/max, ripple, distortion factor, and shape factor
 * for signals in a data container. Implements caching for performance optimization.
 *
 * <p>Used for REST API signal analysis endpoints and GeckoSCRIPT integration.
 */
public final class CharacteristicsCalculator {
    private static final Logger LOGGER = LogManager.getLogger(CharacteristicsCalculator.class);


    private static CharacteristicsCalculator _valueCache = null;
    private static double _startTime;
    private static double _endTime;
    private static int[] _rows;
    private static int _dataHashCode;
    private static int _maxTimeIndex;

    private static boolean isAlreadyCalculated(AbstractDataContainer worksheet, int[] rows, double rng1, double rng2) {
        if (_valueCache == null) {
            return false;
        } else {
            if (worksheet.hashCode() != _dataHashCode) {
                return false;
            }

            if (rows.length == _rows.length) {
                for (int index = 0; index < rows.length; index++) {
                    if (rows[index] != _rows[index]) {
                        return false;
                    }
                }
            } else {
                return false;
            }

            if (rng1 != _startTime || rng2 != _endTime) {
                return false;
            }
            if(worksheet.getMaximumTimeIndex(0) != _maxTimeIndex) {
                return false;
            }

            return true;
        }
    }
    private final double[] _avg;
    private final double[] _rms2;
    private final double[] _min;
    private final double[] _max;
    private final double[] _peakPeak;
    private final double[] _shape;
    private final double[] _thd;
    private final double[] _klirr;
    private final double[] _ripple;
    private final double[] _gleichrichtwert;
    private final double[] _gsA1;  // Grundschwingungsanteil A1
    private final double[] _gsB1;  // Grundschwingungsanteil B1
    private static final int AVG_CHANNEL = 0;
    private static final int RMS2_CHANNEL = 1;
    private static final int THD_CHANNEL = 2;
    private static final int MIN_CHANNEL = 3;
    private static final int MAX_CHANNEL = 4;
    private static final int RIPPLE_CHANNEL = 5;
    private static final int KLIRR_CHANNEL = 6;
    private static final int SHAPE_CHANNEL = 7;
    private static final int PEAK_PEAK_CHANNEL = 8;
    private static final int TOT_CHANNELS = 9;
    private static final double TIMETHRESHOLD = 1e-2;
    private boolean _isValid = false;

    private CharacteristicsCalculator(final AbstractDataContainer worksheet, final int[] rows,
            final double rng1, final double rng2) {
        final int numberOfDataRows = worksheet.getRowLength();
        _avg = new double[numberOfDataRows];
        _rms2 = new double[numberOfDataRows];
        _min = new double[numberOfDataRows];
        _max = new double[numberOfDataRows];
        _peakPeak = new double[numberOfDataRows];
        _shape = new double[numberOfDataRows];
        _thd = new double[numberOfDataRows];
        _klirr = new double[numberOfDataRows];
        _ripple = new double[numberOfDataRows];
        _gleichrichtwert = new double[numberOfDataRows];
        _gsA1 = new double[numberOfDataRows];  // Grundschwingungsanteil A1
        _gsB1 = new double[numberOfDataRows];  // Grundschwingungsanteil B1

        for (int i = 0; i < _max.length; i++) {
            _max[i] = -Double.MAX_VALUE;
            _min[i] = Double.MAX_VALUE;
        }

        calculate(worksheet, rows, rng1, rng2);
        _isValid = true;
    }

    public double getAVGValue(final int index) {
        return _avg[index];
    }

    public double getRMS2Value(final int index) {
        return _rms2[index];
    }

    public double getMinValue(final int index) {
        return _min[index];
    }

    public double getPeakToPeakValue(final int index) {
        return _peakPeak[index];
    }

    public double getMaxValue(final int index) {
        return _max[index];
    }

    public double getShapeValue(final int index) {
        return _shape[index];
    }

    public double getTHDValue(final int index) {
        return _thd[index];
    }

    public double getKlirrValue(final int index) {
        return _klirr[index];
    }

    public double getRippleValue(final int index) {
        return _ripple[index];
    }

    public boolean isValid() {
        return _isValid;
    }

    public void setInvalid() {
        _isValid = false;
    }

    private double[] checkCalculationBounds(final AbstractDataContainer worksheet, final double start, final double end) {
        final int maxIndex = worksheet.getMaximumTimeIndex(0);
        final int startIndex = worksheet.findTimeIndex(start, 0);
        final int endIndex = worksheet.findTimeIndex(end, 0);

        final double[] bounderies = {start, end};

        if (startIndex > endIndex || start > end) {
            throw new RuntimeException("Lower bound > Upper bound");
        }
        if (start < 0) {
            bounderies[0] = worksheet.getTimeValue(startIndex, 0);
            LOGGER.info("Changed startTime to: " + bounderies[0]);
        }

        final double maxTime = worksheet.getTimeValue(maxIndex, 0);
        if (end > maxTime && Math.abs(end - maxTime) > TIMETHRESHOLD) {
            bounderies[1] = maxTime;
            LOGGER.info("Changed endTime to: " + bounderies[1]);
            LOGGER.info("Difference range: " + Math.abs(bounderies[1] - maxTime));
        }

        if (start != bounderies[0] && end != bounderies[1]) {
            throw new IndexOutOfBoundsException("Error: Invalid bounds");
        } else {
            if (start != bounderies[0]) {
                throw new IndexOutOfBoundsException("Error: Invalid lower bound");
            }
            if (end != bounderies[1]) {
                throw new IndexOutOfBoundsException("Error: Invalid upper bound");
            }
        }

        return bounderies;
    }

    private void calculate(final AbstractDataContainer worksheet, final int[] rows, final double start, final double end) {
        assert _avg != null;
        final double[] bounderies = checkCalculationBounds(worksheet, start, end);
        final double rng1 = bounderies[0];
        final double rng2 = bounderies[1];


        final int dataRowLength = rows.length;
        final int maxTimeIndex = worksheet.getMaximumTimeIndex(0);
        int startIndex = worksheet.findTimeIndex(rng1, 0);
        // Ensure startIndex covers rng1 when findTimeIndex returns the first index >= rng1
        while (startIndex > 0 && worksheet.getTimeValue(startIndex, 0) > rng1) {
            startIndex--;
        }

        // First pass: determine actual covered integration span [actualStart, actualEnd]
        // clamped to [rng1, rng2] so the fundamental Fourier frequency matches the
        // integrated interval even when rng2 lies slightly beyond the last sample.
        double actualStart = Double.NaN;
        double actualEnd = Double.NaN;
        double coveredT = 0.0;
        for (int i1 = startIndex; i1 < maxTimeIndex; i1++) {
            final double t0 = worksheet.getTimeValue(i1, 0);
            final double t1 = worksheet.getTimeValue(i1 + 1, 0);
            if (t1 <= t0) {
                continue;
            }
            if (t0 >= rng2) {
                break;
            }
            final double segStart = Math.max(t0, rng1);
            final double segEnd = Math.min(t1, rng2);
            if (segEnd <= segStart) {
                continue;
            }
            if (Double.isNaN(actualStart)) {
                actualStart = segStart;
            }
            actualEnd = segEnd;
            coveredT += (segEnd - segStart);
        }

        if (coveredT <= 0.0 || Double.isNaN(actualStart) || Double.isNaN(actualEnd)) {
            for (int i2 = 0; i2 < dataRowLength; i2++) {
                _min[i2] = 0.0;
                _max[i2] = 0.0;
                _peakPeak[i2] = 0.0;
            }
        } else {
            final double phaseScale = 2.0 * Math.PI / coveredT;

            for (int i1 = startIndex; i1 < maxTimeIndex; i1++) {
                final double t0 = worksheet.getTimeValue(i1, 0);
                final double t1 = worksheet.getTimeValue(i1 + 1, 0);
                if (t1 <= t0) {
                    continue;
                }
                if (t0 >= rng2) {
                    break;
                }
                final double segStart = Math.max(t0, rng1);
                final double segEnd = Math.min(t1, rng2);
                final double deltaT = segEnd - segStart;
                if (deltaT <= 0.0) {
                    continue;
                }

                final double rawDt = t1 - t0;
                final double alpha0 = (segStart == t0) ? 0.0 : (segStart - t0) / rawDt;
                final double alpha1 = (segEnd == t1) ? 1.0 : (segEnd - t0) / rawDt;

                final double omegaT0 = phaseScale * (segStart - actualStart);
                final double omegaT1 = phaseScale * (segEnd - actualStart);
                final double sin0 = Math.sin(omegaT0);
                final double cos0 = Math.cos(omegaT0);
                final double sin1 = Math.sin(omegaT1);
                final double cos1 = Math.cos(omegaT1);
                final double halfDt = 0.5 * deltaT;

                for (int i2 = 0; i2 < dataRowLength; i2++) {
                    final int row = rows[i2];
                    final double v0 = worksheet.getValue(row, i1);
                    final double v1 = worksheet.getValue(row, i1 + 1);
                    final double y0 = (alpha0 == 0.0) ? v0 : v0 + (v1 - v0) * alpha0;
                    final double y1 = (alpha1 == 1.0) ? v1 : v0 + (v1 - v0) * alpha1;

                    _avg[i2] += halfDt * (y0 + y1);
                    _rms2[i2] += halfDt * (y0 * y0 + y1 * y1);
                    _min[i2] = Math.min(_min[i2], Math.min(y0, y1));
                    _max[i2] = Math.max(_max[i2], Math.max(y0, y1));
                    // Exact integral of |y(t)| over a linear segment, weighted by deltaT
                    // so _gleichrichtwert has the same units as _rms2 and _shape is dimensionless.
                    final double abs0 = Math.abs(y0);
                    final double abs1 = Math.abs(y1);
                    if ((y0 < 0.0 && y1 > 0.0) || (y0 > 0.0 && y1 < 0.0)) {
                        _gleichrichtwert[i2] += halfDt * (y0 * y0 + y1 * y1) / (abs0 + abs1);
                    } else {
                        _gleichrichtwert[i2] += halfDt * (abs0 + abs1);
                    }
                    _gsA1[i2] += halfDt * (y0 * cos0 + y1 * cos1);
                    _gsB1[i2] += halfDt * (y0 * sin0 + y1 * sin1);
                }
            }

            //-------------------
            // Auswertung:
            for (int i2 = 0; i2 < dataRowLength; i2++) {
                _peakPeak[i2] = _max[i2] - _min[i2];
                _avg[i2] /= coveredT;
                final double meanSq = Math.max(0.0, _rms2[i2] / coveredT);
                _rms2[i2] = Math.sqrt(meanSq);  // ab hier ist rms2 nicht mehr der quadratische Wert!!
                _gleichrichtwert[i2] /= coveredT;
                if (_gleichrichtwert[i2] > 0.0) {
                    _shape[i2] = _rms2[i2] / _gleichrichtwert[i2];
                } else {
                    _shape[i2] = 0.0;
                }

                _gsA1[i2] /= coveredT / 2.0;
                _gsB1[i2] /= coveredT / 2.0;
                final double fundamentalSq = (_gsA1[i2] * _gsA1[i2] + _gsB1[i2] * _gsB1[i2]) / 2.0;
                final double cancelFloor = 1e-12 * meanSq;
                final double rawHighHarmSq = meanSq - fundamentalSq - _avg[i2] * _avg[i2];
                final double highHarmSq = rawHighHarmSq > cancelFloor ? rawHighHarmSq : 0.0;
                final double sqrtHighHarm = Math.sqrt(Math.max(0.0, highHarmSq));

                if (fundamentalSq > cancelFloor) {
                    _thd[i2] = sqrtHighHarm / Math.sqrt(fundamentalSq);
                } else {
                    _thd[i2] = 0.0;
                }

                if (_rms2[i2] > 0.0) {
                    _klirr[i2] = sqrtHighHarm / _rms2[i2];
                } else {
                    _klirr[i2] = 0.0;
                }

                if (_avg[i2] == 0.0) {
                    _ripple[i2] = 0.0;
                } else {
                    final double rawAcSq = meanSq - _avg[i2] * _avg[i2];
                    final double acSq = rawAcSq > cancelFloor ? rawAcSq : 0.0;
                    _ripple[i2] = Math.sqrt(Math.max(0.0, acSq)) / Math.abs(_avg[i2]);
                }
            }
        }

        //Cache Object for further calculations
        _valueCache = this;
        _startTime = start;
        _endTime = end;
        _rows = rows;
        _dataHashCode = worksheet.hashCode();
        _maxTimeIndex = maxTimeIndex;


    }

    /**
     * Creates a characteristics calculator for all signals in the worksheet.
     *
     * @param worksheet Container which holds the data.
     * @param rng1 time value to start the calculation
     * @param rng2 time value where to stop the calculation
     * @return data structure which contains the results
     */
    public static CharacteristicsCalculator calculateFabric(final AbstractDataContainer worksheet,
            final double rng1, final double rng2) {
        int[] rows = new int[worksheet.getRowLength()];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = i;
        }
        return calculateFabric(worksheet, rows, rng1, rng2);
    }

    @SuppressFBWarnings(value = "MS_EXPOSE_REP",
            justification = "Intentionally returns cached _valueCache instance for performance - callers expect cached object")
    public static CharacteristicsCalculator calculateFabric(final AbstractDataContainer worksheet, final int[] rows,
            final double rng1, final double rng2) {
        if (isAlreadyCalculated(worksheet, rows, rng1, rng2)) {
            return _valueCache;
        } else {
            return new CharacteristicsCalculator(worksheet, rows, rng1, rng2);
        }
    }

    /**
     * Returns all characteristic values for a specific channel.
     *
     * @param channel the signal channel index
     * @return array containing [AVG, RMS, THD, MIN, MAX, RIPPLE, KLIRR, SHAPE, PEAK_PEAK]
     * @throws GeckoInvalidArgumentException if channel index is invalid
     */
    public double[] getChannelCharacteristics(final int channel) throws GeckoInvalidArgumentException {
        final double[] characteristics = new double[TOT_CHANNELS];

        if (channel >= _avg.length) {
            throw new GeckoInvalidArgumentException("non-existant scope channel: " + channel);
        } else {
            characteristics[AVG_CHANNEL] = _avg[channel];
            characteristics[RMS2_CHANNEL] = _rms2[channel];
            characteristics[THD_CHANNEL] = _thd[channel];
            characteristics[MIN_CHANNEL] = _min[channel];
            characteristics[MAX_CHANNEL] = _max[channel];
            characteristics[RIPPLE_CHANNEL] = _ripple[channel];
            characteristics[KLIRR_CHANNEL] = _klirr[channel];
            characteristics[SHAPE_CHANNEL] = _shape[channel];
            characteristics[PEAK_PEAK_CHANNEL] = _peakPeak[channel];

            return characteristics;
        }

    }
}
