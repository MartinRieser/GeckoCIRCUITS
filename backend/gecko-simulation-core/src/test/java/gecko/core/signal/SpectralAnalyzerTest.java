/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY
 *  WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 *  PARTICULAR PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.signal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpectralAnalyzerTest {

    @Test
    void extractsExactMagnitudeAndPhaseForCoherentCosineAndSine() {
        int n = 1024;
        int bin = 16;
        double amp = 5.0;
        double dc = 2.5;
        double[] samples = new double[n];
        for (int k = 0; k < n; k++) {
            samples[k] = dc + amp * Math.cos((2.0 * Math.PI * bin * k) / n);
        }

        SpectralAnalyzer.Spectrum spec = SpectralAnalyzer.analyzeReal(samples, SpectralAnalyzer.Window.RECT);
        assertEquals(n, spec.fftSize());
        assertEquals(n / 2, spec.binCount());
        assertEquals(1.0, spec.enbw(), 1e-12);
        assertEquals(dc, spec.magnitudePeak()[0], 1e-9);
        assertEquals(amp, spec.magnitudePeak()[bin], 1e-9);
        assertEquals(amp / Math.sqrt(2.0), spec.magnitudeRms(bin), 1e-9);
        assertEquals(0.0, spec.phaseRad()[bin], 1e-9);

        // Pure sine has phase -pi/2 under standard DFT convention exp(-j*w*t)
        for (int k = 0; k < n; k++) {
            samples[k] = amp * Math.sin((2.0 * Math.PI * bin * k) / n);
        }
        SpectralAnalyzer.Spectrum sinSpec = SpectralAnalyzer.analyzeReal(samples, SpectralAnalyzer.Window.RECT);
        assertEquals(amp, sinSpec.magnitudePeak()[bin], 1e-9);
        assertEquals(-Math.PI / 2.0, sinSpec.phaseRad()[bin], 1e-9);
    }

    @Test
    void hannAndBlackmanWindowsMatchExpectedEnbwAndSuppressLeakage() {
        int n = 1024;
        int bin = 20;
        double amp = 3.0;
        double[] samples = new double[n];
        for (int k = 0; k < n; k++) {
            samples[k] = amp * Math.sin((2.0 * Math.PI * bin * k) / n);
        }

        SpectralAnalyzer.Spectrum hann = SpectralAnalyzer.analyzeReal(samples, SpectralAnalyzer.Window.HANN);
        assertEquals(1.5, hann.enbw(), 1e-9);
        assertEquals(amp, hann.magnitudePeak()[bin], 1e-9);
        assertTrue(hann.magnitudePeak()[bin + 3] < 1e-12);

        SpectralAnalyzer.Spectrum bm = SpectralAnalyzer.analyzeReal(samples, SpectralAnalyzer.Window.BLACKMAN);
        assertEquals(1.7267573696145126, bm.enbw(), 1e-6);
        assertEquals(amp, bm.magnitudePeak()[bin], 1e-9);
        assertTrue(bm.magnitudePeak()[bin + 4] < 1e-12);
    }

    @Test
    void supportsNonPowerOfTwoLengthsAndWindowNameParsing() {
        int n = 300;
        int bin = 10;
        double amp = 4.0;
        double[] samples = new double[n];
        for (int k = 0; k < n; k++) {
            samples[k] = amp * Math.cos((2.0 * Math.PI * bin * k) / n);
        }

        SpectralAnalyzer.Spectrum spec = SpectralAnalyzer.analyzeReal(
                samples, SpectralAnalyzer.Window.fromName("HANN"));
        assertEquals(SpectralAnalyzer.Window.HANN, spec.window());
        assertEquals(amp, spec.magnitudePeak()[bin], 1e-9);

        assertEquals(SpectralAnalyzer.Window.BLACKMAN, SpectralAnalyzer.Window.fromName("blackman"));
        assertEquals(SpectralAnalyzer.Window.RECT, SpectralAnalyzer.Window.fromName(null));
        assertEquals(SpectralAnalyzer.Window.RECT, SpectralAnalyzer.Window.fromName("unknown"));
    }

    @Test
    void rejectsNullOrTooShortSignals() {
        assertThrows(IllegalArgumentException.class,
                () -> SpectralAnalyzer.analyzeReal(null, SpectralAnalyzer.Window.RECT));
        assertThrows(IllegalArgumentException.class,
                () -> SpectralAnalyzer.analyzeReal(new double[]{1.0}, SpectralAnalyzer.Window.HANN));
    }
}
