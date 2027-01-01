/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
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
package gecko.core.datacontainer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class DataContainerSimple extends AbstractDataContainer implements DataContainerValuesSettable {
    private static final Logger LOGGER = LogManager.getLogger(DataContainerSimple.class);

    protected float[][] _data;
    private static final int MEGA_BYTE = 1048000;
    private static final int DOUBLE_BYTES = Double.BYTES;
    private static final int FLOAT_BYTES = Float.BYTES;
    private AbstractTimeSeries _timeSerieArray;
    private String[] _signalNames;
    private int _maximumIndex = -1;
    private final float[] _minValues;
    private final float[] _maxValues;
    private final boolean[] _hasValue;
    private final HiLoData[] _abMinMaxValues;
    private ContainerStatus _containerStatus;

    public static DataContainerSimple fabricConstantDtTimeSeries(final int rows, final int columns) {
        DataContainerSimple returnValue = new DataContainerSimple(rows, columns);
        returnValue._timeSerieArray = new TimeSeriesConstantDt();
        return returnValue;
    }
    public static DataContainerSimple fabricArrayTimeSeries(final int rows, final int columns) {
        DataContainerSimple returnValue = new DataContainerSimple(rows, columns);
        returnValue._timeSerieArray = new TimeSeriesArray(columns);
        return returnValue;
    }
    public DataContainerSimple(final int rows, final int columns) {
        _data = new float[rows][columns];
        _minValues = new float[rows];
        _maxValues = new float[rows];
        _hasValue = new boolean[rows];
        _abMinMaxValues = new HiLoData[rows];
        _signalNames = new String[rows];
    }
    public void deleteDataReference() {
        _data = null;
        _timeSerieArray = null;
        System.gc();
    }
    public double getNiceMaximumXValue() {
        double maxXValue = 0;
        maxXValue = Math.max(maxXValue, _timeSerieArray.getValue(_timeSerieArray.getMaximumIndex()));
        NiceScale niceScale = new NiceScale(HiLoData.hiLoDataFabric(0, (float) maxXValue));
        return niceScale.getNiceLimits()._yHi;
    }
    @Override
    public final float getValue(final int row, final int column) {
        return _data[row][column];
    }
    private void updateMinMax(final int row, final float value) {
        if (!_hasValue[row] || _maxValues[row] != _maxValues[row] || _minValues[row] != _minValues[row]) {
            _minValues[row] = value;
            _maxValues[row] = value;
            _hasValue[row] = true;
            _abMinMaxValues[row] = null;
        } else if (value < _minValues[row]) {
            _minValues[row] = value;
            _abMinMaxValues[row] = null;
        } else if (value > _maxValues[row]) {
            _maxValues[row] = value;
            _abMinMaxValues[row] = null;
        }
    }

    public final void setValue(final float value, final int row, final int column) {
        assert row < _data.length : "size: " + _data.length + " " + row;
        assert row > 0;
        updateMinMax(row, value);
        if (column >= _data[row].length || column < 0) {
            return;
        }
        if (column < _data[row].length) {
            _data[row][column] = value;
        }
    }
    @Override
    public final int getRowLength() {
        return _data.length;
    }
    @Override
    public final HiLoData getHiLoValue(final int row, final int columnStart, final int columnStop) {
        assert columnStart <= columnStop;
        HiLoData hiLoData = null;
        for (int index = columnStart; index < columnStop; index++) {
            hiLoData = HiLoData.mergeFromValue(hiLoData, _data[row][index]);
        }
        return hiLoData;
    }
    @Override
    public final double getTimeValue(final int column, final int row) {
        return _timeSerieArray.getValue(column);
    }
    @Override
    public final int getMaximumTimeIndex(final int row) {
        return _maximumIndex;
    }
    @Override
    public void insertValuesAtEnd(final float[] values, final double timeValue) {
        _maximumIndex++;
        if (_data.length > 0 && _maximumIndex >= _data[0].length) {
            int newCap = Math.max(_maximumIndex + 1, Math.max(16, _data[0].length * 2));
            for (int i = 0; i < _data.length; i++) {
                _data[i] = java.util.Arrays.copyOf(_data[i], newCap);
            }
        }
        _timeSerieArray.setValue(_maximumIndex, timeValue);
        for (int i = 0; i < values.length; i++) {
            final float value = values[i];
            _data[i][_maximumIndex] = value;
            updateMinMax(i, value);
        }
    }
    @Override
    public final HiLoData getAbsoluteMinMaxValue(final int row) {
        try {
            HiLoData returnValue = _abMinMaxValues[row];
            if (returnValue == null && _hasValue[row]) {
                returnValue = HiLoData.hiLoDataFabric(_minValues[row], _maxValues[row]);
                _abMinMaxValues[row] = returnValue;
            }
            return returnValue;
        } catch (ArrayIndexOutOfBoundsException ex) {
            LOGGER.error("ArrayIndexOutOfBoundsException at index: " + row + ", _abMinMaxValues = " + _abMinMaxValues.length, ex);
        }
        if (_abMinMaxValues.length > 0 && _abMinMaxValues[0] == null && _hasValue[0]) {
            _abMinMaxValues[0] = HiLoData.hiLoDataFabric(_minValues[0], _maxValues[0]);
        }
        return _abMinMaxValues[0];
    }
    @Override
    public final int findTimeIndex(final double time, final int row) {
        int returnValue = 0;
        for (int i = 0; i < this.getMaximumTimeIndex(0); i++) {
            if (_timeSerieArray.getValue(i) < time) {
                returnValue++;
            } else {
                return returnValue;
            }
        }
        return returnValue;
    }
    @Override
    public final int getUsedRAMSizeInMB() {
        return (_data.length * _data[0].length * FLOAT_BYTES + _timeSerieArray.getMaximumIndex() * DOUBLE_BYTES) / MEGA_BYTE;
    }
    @Override
    public final long getCachedRAMSizeInMB() {
        return getUsedRAMSizeInMB();
    }
    @Override
    public Object getDataValueInInterval(double intervalStart, double intervalStop, int columnIndex) {
        final int startIndex = _timeSerieArray.findTimeIndex(intervalStart);
        final int stopIndex = _timeSerieArray.findTimeIndex(intervalStop);
        if (startIndex == 0 && stopIndex == 0) {
            double firstTimeValue = _timeSerieArray.getValue(0);
            if (intervalStart <= firstTimeValue && intervalStop >= firstTimeValue) {
                return getValue(columnIndex, 0);
            }
        }
        if (startIndex == stopIndex) {
            return null;
        }
        if (startIndex + 1 == stopIndex) {
            final double timeValue = _timeSerieArray.getValue(stopIndex);
            if (timeValue > intervalStop || timeValue < intervalStart) {
                return null;
            } else {
                return getValue(columnIndex, startIndex + 1);
            }
        }
        return getHiLoValue(columnIndex, startIndex + 1, stopIndex);
    }
    @Override
    public String getSignalName(final int row) {
        if (_signalNames.length <= row) {
            return " ";
        }
        if (_signalNames[row] != null) {
            return _signalNames[row];
        }
        return " ";
    }
    public final void setSignalName(final String name, final int row) {
        _signalNames[row] = name;
    }
    @Override
    public String getXDataName() {
        return "Sample";
    }
    @Override
    public ContainerStatus getContainerStatus() {
        return _containerStatus;
    }
    @Override
    public void setContainerStatus(ContainerStatus containerStatus) {
        _containerStatus = containerStatus;
    }
    @Override
    public boolean isInvalidNumbers(int row) {
        return true;
    }
    @Override
    public AbstractTimeSeries getTimeSeries(final int row) {
        return _timeSerieArray;
    }
    /**
     * Compacts recorded waveform rows in-place by keeping every {@code stride}-th sample,
     * preserving exact timestamps for each kept row and recomputing min/max bounds.
     *
     * @param stride sampling stride ({@code <= 1} is a no-op)
     */
    public void compactByStride(final int stride) {
        if (stride <= 1 || _maximumIndex < 0) {
            return;
        }
        if (!(_timeSerieArray instanceof TimeSeriesArray)) {
            TimeSeriesArray arrayTs = new TimeSeriesArray(_maximumIndex + 1);
            for (int i = 0; i <= _maximumIndex; i++) {
                arrayTs.setValue(i, _timeSerieArray.getValue(i));
            }
            _timeSerieArray = arrayTs;
        }
        ((TimeSeriesArray) _timeSerieArray).compactByStride(stride);

        int newLength = 0;
        for (int row = 0; row < _data.length; row++) {
            float[] rowData = _data[row];
            _hasValue[row] = false;
            _abMinMaxValues[row] = null;
            int writeIdx = 0;
            for (int readIdx = 0; readIdx <= _maximumIndex; readIdx += stride) {
                float value = rowData[readIdx];
                rowData[writeIdx++] = value;
                updateMinMax(row, value);
            }
            newLength = writeIdx;
        }
        if (_data.length == 0) {
            newLength = _timeSerieArray.getMaximumIndex() + 1;
        }
        _maximumIndex = newLength - 1;
    }

    /**
     * @deprecated Always throws {@link UnsupportedOperationException}; use
     *     {@link #getValue(int, int)} or {@link #getTimeSeries(int)} instead.
     */
    @Deprecated(forRemoval = true)
    @SuppressWarnings("removal")
    @Override
    public float[] getDataArray() {
        // ALLOWED: DataContainerSimple stores 2D time-series data; flat-array access is intentionally unsupported
        throw new UnsupportedOperationException(
                "DataContainerSimple has no flat data array; use getValue(row, column) or getTimeSeries(row)");
    }
}
