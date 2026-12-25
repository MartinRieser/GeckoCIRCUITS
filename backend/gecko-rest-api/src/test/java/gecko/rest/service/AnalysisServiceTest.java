package gecko.rest.service;

import gecko.rest.model.analysis.CharacteristicsResponse;
import gecko.rest.model.analysis.SignalAnalysisRequest;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnalysisServiceTest {

    private final SimulationService simulationService = mock(SimulationService.class);
    private final AnalysisService service = new AnalysisService(simulationService);

    @Test
    void characteristicsFromSimulationReferenceDerivesSampleRateAndSlicesWindow() {
        double[] time = {0.0, 0.1, 0.2, 0.3, 0.4, 0.5};
        double[] signal = {0.0, 1.0, 2.0, 3.0, 4.0, 5.0};
        when(simulationService.getSignalData("sim-1", "sig")).thenReturn(signal);
        when(simulationService.getSignalData("sim-1", "time")).thenReturn(time);

        SignalAnalysisRequest request = new SignalAnalysisRequest();
        request.setSimulationId("sim-1");
        request.setSignalName("sig");
        request.setStartTime(0.2);
        request.setEndTime(0.4);

        CharacteristicsResponse response = service.computeCharacteristics(request);

        assertEquals(3, response.getSampleCount());
        assertEquals(2.0, response.getMin(), 1e-9);
        assertEquals(3.0, response.getMax(), 1e-9);
        assertEquals(1.0, response.getPeakToPeak(), 1e-9);
    }

    @Test
    void emptyTimeWindowIsRejected() {
        double[] time = {0.0, 0.1, 0.2};
        double[] signal = {0.0, 1.0, 2.0};
        when(simulationService.getSignalData("sim-1", "sig")).thenReturn(signal);
        when(simulationService.getSignalData("sim-1", "time")).thenReturn(time);

        SignalAnalysisRequest request = new SignalAnalysisRequest();
        request.setSimulationId("sim-1");
        request.setSignalName("sig");
        request.setStartTime(0.15);
        request.setEndTime(0.05);

        assertThrows(ResponseStatusException.class, () -> service.computeCharacteristics(request));
    }

    @Test
    void rawDataStillRequiresSampleRate() {
        SignalAnalysisRequest request = new SignalAnalysisRequest();
        request.setData(new double[]{0.0, 1.0, 2.0});
        request.setSignalName("raw");

        assertThrows(ResponseStatusException.class, () -> service.computeCharacteristics(request));
    }

    @Test
    void fourierFromSimulationReferenceDerivesSampleRateAndSlicesWindow() {
        int count = 200;
        double dt = 0.001;
        double[] time = new double[count];
        double[] signal = new double[count];
        for (int i = 0; i < count; i++) {
            time[i] = i * dt;
            signal[i] = Math.sin(2.0 * Math.PI * 5.0 * time[i]);
        }
        when(simulationService.getSignalData("sim-1", "sig")).thenReturn(signal);
        when(simulationService.getSignalData("sim-1", "time")).thenReturn(time);

        SignalAnalysisRequest request = new SignalAnalysisRequest();
        request.setSimulationId("sim-1");
        request.setSignalName("sig");
        request.setStartTime(0.02);
        request.setEndTime(0.12);

        var response = service.computeFourier(request, 3);

        assertEquals("sig", response.getSignalName());
        assertEquals(10.0, response.getBaseFrequency(), 1e-6);
    }

    @Test
    void invalidExplicitSampleRateIsRejectedEvenWithSimulationReference() {
        double[] time = {0.0, 0.1, 0.2, 0.3};
        double[] signal = {0.0, 1.0, 2.0, 3.0};
        when(simulationService.getSignalData("sim-1", "sig")).thenReturn(signal);
        when(simulationService.getSignalData("sim-1", "time")).thenReturn(time);

        for (double badRate : new double[]{0.0, -10.0}) {
            SignalAnalysisRequest request = new SignalAnalysisRequest();
            request.setSimulationId("sim-1");
            request.setSignalName("sig");
            request.setSampleRate(badRate);

            ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> service.computeCharacteristics(request)
            );
            assertEquals(400, ex.getStatusCode().value());
        }
    }

    @Test
    void fourierDerivesSampleRateFromSlicedWindowAndFetchesTimeOnce() {
        // Coarse spacing before t=1.0, fine spacing (dt=0.001) inside [1.0, 1.1].
        int windowPoints = 101;
        double[] time = new double[1 + windowPoints];
        double[] signal = new double[1 + windowPoints];
        time[0] = 0.0;
        signal[0] = 0.0;
        for (int i = 0; i < windowPoints; i++) {
            time[1 + i] = 1.0 + i * 0.001;
            signal[1 + i] = Math.sin(2.0 * Math.PI * 10.0 * (time[1 + i] - 1.0));
        }
        when(simulationService.getSignalData("sim-1", "sig")).thenReturn(signal);
        when(simulationService.getSignalData("sim-1", "time")).thenReturn(time);

        SignalAnalysisRequest request = new SignalAnalysisRequest();
        request.setSimulationId("sim-1");
        request.setSignalName("sig");
        request.setStartTime(1.0);
        request.setEndTime(1.1);

        var response = service.computeFourier(request, 3);

        assertEquals(10.0, response.getBaseFrequency(), 1e-6);
        verify(simulationService, times(1)).getSignalData("sim-1", "time");
    }
}
