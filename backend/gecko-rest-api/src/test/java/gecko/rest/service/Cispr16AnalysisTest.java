package gecko.rest.service;

import gecko.rest.model.analysis.Cispr16Response;
import gecko.rest.model.analysis.SignalAnalysisRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class Cispr16AnalysisTest {

    private final AnalysisService service = new AnalysisService(mock(SimulationService.class));

    private static double[] sine(double ampPeak, double freqHz, double sampleRate, int count) {
        double[] out = new double[count];
        for (int i = 0; i < count; i++) {
            out[i] = ampPeak * Math.sin(2.0 * Math.PI * freqHz * i / sampleRate);
        }
        return out;
    }

    @Test
    void pureSineMatchesExactRmsVoltsAndDbuv() {
        // 1024-sample window inside 2049 total samples => resampledN = 1024
        double sampleRate = 1_024_000.0; // 1 kHz bin spacing at N=1024
        double f0 = 150_000.0;           // exact bin k = 150
        double ampPeak = 1.0;
        double[] data = sine(ampPeak, f0, sampleRate, 2050);

        SignalAnalysisRequest req = new SignalAnalysisRequest();
        req.setSignalName("LISN.1_meas");
        req.setData(data);
        req.setSampleRate(sampleRate);

        Cispr16Response resp = service.computeCispr16(req, false);
        assertEquals("LISN.1_meas", resp.getSignalName());
        assertFalse(resp.isUseBlackman());
        assertEquals(1024, resp.getSampleCount());
        assertEquals(1000.0, resp.getBaseFrequency(), 1.0);

        int peakBin = 0;
        double peakVolts = -1.0;
        for (int k = 1; k < resp.getMagnitudesVolts().length; k++) {
            if (resp.getMagnitudesVolts()[k] > peakVolts) {
                peakVolts = resp.getMagnitudesVolts()[k];
                peakBin = k;
            }
        }
        assertEquals(150_000.0, resp.getFrequencies()[peakBin], 1500.0, "Peak bin must match 150 kHz");
        double expectedRms = ampPeak / Math.sqrt(2.0);
        double expectedDbuv = 20.0 * Math.log10(expectedRms * 1e6); // ~116.99 dBuV
        assertEquals(expectedRms, peakVolts, 0.02 * expectedRms, "Peak magnitude must match RMS voltage");
        assertEquals(expectedDbuv, resp.getMagnitudesDbuv()[peakBin], 0.25, "Peak dBuV must match RMS dBuV");
    }

    @Test
    void multiToneSeparationAndBlackmanWindowSidelobeReduction() {
        double sampleRate = 2_048_000.0;
        double f1 = 150_500.0; // non-bin-centered to induce spectral leakage
        double f2 = 450_000.0;
        int n = 4098;
        double[] data = new double[n];
        for (int i = 0; i < n; i++) {
            double t = i / sampleRate;
            data[i] = 1.0 * Math.sin(2.0 * Math.PI * f1 * t)
                    + 0.25 * Math.sin(2.0 * Math.PI * f2 * t);
        }

        SignalAnalysisRequest req = new SignalAnalysisRequest();
        req.setSignalName("LISN_noise");
        req.setData(data);
        req.setSampleRate(sampleRate);

        Cispr16Response rect = service.computeCispr16(req, false);
        Cispr16Response blackman = service.computeCispr16(req, true);

        assertTrue(blackman.isUseBlackman());
        // Measure sidelobe floor around 300 kHz (midway between 150.5 kHz and 450 kHz)
        int midIdx = (int) Math.round(300_000.0 / rect.getBaseFrequency());
        double rectNoise = rect.getMagnitudesVolts()[midIdx];
        double bmNoise = blackman.getMagnitudesVolts()[midIdx];
        assertTrue(bmNoise < rectNoise * 0.25,
                "Blackman window must substantially reduce leakage sidelobes (rect=" + rectNoise + ", bm=" + bmNoise + ")");
    }
}
