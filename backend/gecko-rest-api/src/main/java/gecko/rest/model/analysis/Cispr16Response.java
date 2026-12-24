package gecko.rest.model.analysis;

/**
 * Response payload for the CISPR-16 conducted-EMI FFT analysis endpoint
 * ({@code POST /api/v1/analysis/cispr16}).
 */
public class Cispr16Response {

    private String signalName;
    private boolean useBlackman;
    private double baseFrequency;
    private int sampleCount;
    private double[] frequencies;
    private double[] magnitudesVolts;
    private double[] magnitudesDbuv;

    public Cispr16Response() {
    }

    public Cispr16Response(String signalName, boolean useBlackman, double baseFrequency,
                           int sampleCount, double[] frequencies,
                           double[] magnitudesVolts, double[] magnitudesDbuv) {
        this.signalName = signalName;
        this.useBlackman = useBlackman;
        this.baseFrequency = baseFrequency;
        this.sampleCount = sampleCount;
        this.frequencies = frequencies;
        this.magnitudesVolts = magnitudesVolts;
        this.magnitudesDbuv = magnitudesDbuv;
    }

    public String getSignalName() {
        return signalName;
    }

    public void setSignalName(String signalName) {
        this.signalName = signalName;
    }

    public boolean isUseBlackman() {
        return useBlackman;
    }

    public void setUseBlackman(boolean useBlackman) {
        this.useBlackman = useBlackman;
    }

    public double getBaseFrequency() {
        return baseFrequency;
    }

    public void setBaseFrequency(double baseFrequency) {
        this.baseFrequency = baseFrequency;
    }

    public int getSampleCount() {
        return sampleCount;
    }

    public void setSampleCount(int sampleCount) {
        this.sampleCount = sampleCount;
    }

    public double[] getFrequencies() {
        return frequencies;
    }

    public void setFrequencies(double[] frequencies) {
        this.frequencies = frequencies;
    }

    public double[] getMagnitudesVolts() {
        return magnitudesVolts;
    }

    public void setMagnitudesVolts(double[] magnitudesVolts) {
        this.magnitudesVolts = magnitudesVolts;
    }

    public double[] getMagnitudesDbuv() {
        return magnitudesDbuv;
    }

    public void setMagnitudesDbuv(double[] magnitudesDbuv) {
        this.magnitudesDbuv = magnitudesDbuv;
    }
}
