package gecko.rest.service;

import gecko.core.datacontainer.DataContainerSimple;
import gecko.core.signal.CharacteristicsCalculator;
import gecko.core.signal.Cispr16Fft;
import gecko.core.signal.FourierGUIless;
import gecko.core.GeckoInvalidArgumentException;
import gecko.rest.model.analysis.CharacteristicsResponse;
import gecko.rest.model.analysis.Cispr16Response;
import gecko.rest.model.analysis.FourierResponse;
import gecko.rest.model.analysis.SignalAnalysisRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

/**
 * Service for signal analysis operations.
 * Provides characteristic analysis and Fourier decomposition for simulation signals.
 *
 * Uses classes from gecko-simulation-core for all calculations (GUI-free).
 */
@Service
public class AnalysisService {

    private static final Logger logger = LoggerFactory.getLogger(AnalysisService.class);

    private final SimulationService simulationService;

    @Autowired
    public AnalysisService(SimulationService simulationService) {
        this.simulationService = simulationService;
    }

    private record ResolvedSignal(double[] data, double[] time) {}

    /**
     * Resolve signal data (and optional sliced time vector) from either raw input
     * or server-side simulation storage.
     *
     * @param request The analysis request containing data or simulation reference
     * @return resolved signal samples and optional sliced time vector
     * @throws ResponseStatusException if data cannot be resolved
     */
    private ResolvedSignal resolveSignal(SignalAnalysisRequest request) {
        // Priority: raw data
        if (request.getData() != null && request.getData().length > 0) {
            return new ResolvedSignal(request.getData(), null);
        }

        // Fallback: server-side simulation lookup
        if (request.getSimulationId() != null && request.getSignalName() != null) {
            double[] data = simulationService.getSignalData(request.getSimulationId(), request.getSignalName());
            if (data == null || data.length == 0) {
                throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Signal '" + request.getSignalName() + "' not found in simulation " + request.getSimulationId()
                );
            }
            double[] time = simulationService.getSignalData(request.getSimulationId(), "time");
            return sliceToTimeWindow(data, time, request.getStartTime(), request.getEndTime());
        }

        // No data source
        throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "Either supply 'data' with 'sampleRate', or provide 'simulationId' + 'signalName'"
        );
    }

    private static ResolvedSignal sliceToTimeWindow(double[] data, double[] time, Double startTime, Double endTime) {
        if (time == null || time.length != data.length) {
            return new ResolvedSignal(data, time);
        }
        int startIdx = 0;
        int endIdx = data.length;
        if (startTime != null) {
            startIdx = lowerBound(time, startTime);
        }
        if (endTime != null) {
            endIdx = upperBound(time, endTime);
        }
        if (endIdx <= startIdx) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Requested analysis time window contains no samples"
            );
        }
        if (startIdx == 0 && endIdx == data.length) {
            return new ResolvedSignal(data, time);
        }
        return new ResolvedSignal(
            Arrays.copyOfRange(data, startIdx, endIdx),
            Arrays.copyOfRange(time, startIdx, endIdx)
        );
    }

    private static int lowerBound(double[] time, double threshold) {
        int low = 0;
        int high = time.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (time[mid] < threshold) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private static int upperBound(double[] time, double threshold) {
        int low = 0;
        int high = time.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (time[mid] <= threshold) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private double resolveSampleRate(SignalAnalysisRequest request, double[] time) {
        Double sampleRate = request.getSampleRate();
        if (sampleRate != null) {
            if (sampleRate > 0 && Double.isFinite(sampleRate)) {
                return sampleRate;
            }
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Valid sampleRate > 0 is required"
            );
        }
        if (time != null && time.length >= 2) {
            double span = time[time.length - 1] - time[0];
            if (span > 0 && Double.isFinite(span)) {
                return (time.length - 1) / span;
            }
        }
        throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "Valid sampleRate > 0 is required for raw data analysis"
        );
    }

    /**
     * Build a DataContainerSimple from raw signal data with constant sample rate.
     *
     * @param data signal values
     * @param sampleRate samples per second
     * @return DataContainerSimple initialized with time series
     */
    private DataContainerSimple buildContainer(double[] data, double sampleRate) {
        DataContainerSimple container = DataContainerSimple.fabricConstantDtTimeSeries(1, data.length);
        double dt = 1.0 / sampleRate;
        for (int i = 0; i < data.length; i++) {
            container.insertValuesAtEnd(new float[]{(float) data[i]}, i * dt);
        }
        return container;
    }

    /**
     * Compute signal characteristics (AVG, RMS, THD, MIN, MAX, etc.).
     *
     * @param request Analysis request with raw data or simulation reference
     * @return CharacteristicsResponse with computed metrics
     * @throws ResponseStatusException on invalid request or calculation error
     */
    public CharacteristicsResponse computeCharacteristics(SignalAnalysisRequest request) {
        try {
            // Resolve data source
            ResolvedSignal resolved = resolveSignal(request);
            double[] data = resolved.data();

            if (data == null || data.length < 2) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Insufficient data points for analysis (minimum 2 required)"
                );
            }

            double sampleRate = resolveSampleRate(request, resolved.time());

            // Build data container
            DataContainerSimple container = buildContainer(data, sampleRate);

            // Calculate time range
            double duration = (data.length - 1) / sampleRate;

            // Calculate characteristics using gecko-core
            try {
                CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
                    container,
                    0.0,  // start time
                    duration  // end time
                );

                // Extract metrics for signal 0
                double[] metrics = calc.getChannelCharacteristics(0);

                // Build response
                CharacteristicsResponse response = CharacteristicsResponse.of(
                    metrics,
                    data.length,
                    request.getSignalName()
                );

                return response;
            } catch (GeckoInvalidArgumentException e) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Characteristics calculation failed: " + e.getMessage(),
                    e
                );
            }

        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Unexpected error in computeCharacteristics", e);
            throw new ResponseStatusException(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Analysis failed: " + e.getMessage(),
                e
            );
        }
    }

    /**
     * Compute Fourier harmonic decomposition for a signal.
     *
     * @param request Analysis request with raw data or simulation reference
     * @param harmonics Number of harmonics to compute (0-based, so 10 = DC through 10th harmonic)
     * @return FourierResponse with An, Bn, Cn, Jn coefficients
     * @throws ResponseStatusException on invalid request or calculation error
     */
    public FourierResponse computeFourier(SignalAnalysisRequest request, int harmonics) {
        try {
            // Validate harmonics
            if (harmonics < 0) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Harmonics count must be >= 0"
                );
            }

            // Resolve data source
            ResolvedSignal resolved = resolveSignal(request);
            double[] data = resolved.data();

            if (data == null || data.length < 2) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Insufficient data points for Fourier analysis (minimum 2 required)"
                );
            }

            double sampleRate = resolveSampleRate(request, resolved.time());

            // Build data container
            DataContainerSimple container = buildContainer(data, sampleRate);

            // Calculate time range
            double duration = (data.length - 1) / sampleRate;

            // Calculate base frequency
            double baseFreq = 1.0 / duration;

            // Perform Fourier analysis using gecko-core
            try {
                FourierGUIless fourier = new FourierGUIless(
                    container,
                    0.0,  // start time
                    duration,  // end time
                    harmonics
                );

                double[][][] result = fourier.doFourier();

                // Build response
                FourierResponse response = FourierResponse.of(
                    result,
                    0,  // signal index
                    baseFreq,
                    harmonics,
                    request.getSignalName()
                );

                return response;
            } catch (GeckoInvalidArgumentException e) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Fourier analysis failed: " + e.getMessage(),
                    e
                );
            } catch (RuntimeException e) {
                // Catches OutOfMemory wrapped in RuntimeException
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Fourier analysis failed (likely out of memory for large harmonics count): " + e.getMessage(),
                    e
                );
            }

        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Unexpected error in computeFourier", e);
            throw new ResponseStatusException(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Analysis failed: " + e.getMessage(),
                e
            );
        }
    }

    /**
     * Compute CISPR-16 conducted-EMI FFT spectrum (RMS volts and dBµV).
     *
     * <p>Accepts either raw {@code data} or a {@code simulationId} + {@code signalName}
     * reference; {@code sampleRate > 0} is required for raw {@code data} and derived
     * from the simulation time vector for {@code simulationId} references when omitted.</p>
     *
     * @param request Analysis request with raw data or simulation signal reference and optional sampleRate
     * @param useBlackman Whether to apply the Blackman window before FFT
     * @return Cispr16Response with frequencies, RMS magnitudes [V], and levels [dBµV]
     * @throws ResponseStatusException on invalid request or calculation error
     */
    public Cispr16Response computeCispr16(SignalAnalysisRequest request, boolean useBlackman) {
        try {
            ResolvedSignal resolved = resolveSignal(request);
            double[] data = resolved.data();
            if (data == null || data.length < 8) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Insufficient data points for CISPR-16 FFT (minimum 8 required)"
                );
            }
            double sampleRate = resolveSampleRate(request, resolved.time());

            DataContainerSimple container = buildContainer(data, sampleRate);
            Cispr16Fft fft = new Cispr16Fft(container, useBlackman);
            int bins = fft._magnitudes.length;
            double[] frequencies = new double[bins];
            double[] magnitudesVolts = new double[bins];
            double[] magnitudesDbuv = new double[bins];
            for (int k = 0; k < bins; k++) {
                double f = k * fft.baseFrequency;
                double mag = Double.isFinite(fft._magnitudes[k]) ? Math.max(0.0, fft._magnitudes[k]) : 0.0;
                frequencies[k] = Double.isFinite(f) ? f : 0.0;
                magnitudesVolts[k] = mag;
                magnitudesDbuv[k] = 20.0 * Math.log10(Math.max(mag, 1e-12) * 1e6);
            }

            return new Cispr16Response(
                request.getSignalName(),
                useBlackman,
                fft.baseFrequency,
                fft._resampledN,
                frequencies,
                magnitudesVolts,
                magnitudesDbuv
            );
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Unexpected error in computeCispr16", e);
            throw new ResponseStatusException(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "CISPR-16 FFT analysis failed: " + e.getMessage(),
                e
            );
        }
    }
}
