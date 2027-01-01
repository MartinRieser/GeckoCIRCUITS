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
package gecko.core.io;

import gecko.core.allg.SolverType;

import java.util.*;

/**
 * GUI-free representation of a parsed GeckoCIRCUITS circuit model.
 * Contains all simulation parameters and component data extracted from .ipes files.
 *
 * <p>This class is designed for headless operation and contains no Swing/AWT dependencies.</p>
 */
public class CircuitModel {

    // Simulation parameters
    private double simulationDuration;
    private double timeStep;
    private double preSimulationTime;
    private double preSimulationTimeStep;
    private double pauseTime = -1;
    private SolverType solverType = SolverType.SOLVER_BE;

    // File metadata
    private String filePath;
    private String nativeLibraryDir;
    private int fileVersion;
    private int uniqueFileId;
    private String creationDate;
    private String path = "";

    // Display settings (for reference, not used in headless mode)
    private int displayPixels = 16;
    private int fontSize = 12;
    private String fontType = "Arial";
    private int windowWidth = -1;
    private int windowHeight = -1;
    private String worksheetSize = "600x600";

    // Components
    private final List<ComponentData> circuitComponents = new ArrayList<>();
    private final List<ComponentData> controlComponents = new ArrayList<>();
    private final List<ComponentData> thermalComponents = new ArrayList<>();
    private final List<ComponentData> specialComponents = new ArrayList<>();
    private final List<ConnectionData> connections = new ArrayList<>();

    // Optimizer parameters
    private final Map<String, Double> optimizerParameters = new LinkedHashMap<>();
    private List<String> optimizerNames = new ArrayList<>();
    private List<Double> optimizerValues = new ArrayList<>();

    // Signal names
    private String[] dataContainerSignals = new String[0];

    // Osci / Graph view registers (<graphRegisters> block)
    private final List<GraphRegisterData> graphRegisters = new ArrayList<>();

    // Scripting (if present)
    private String scripterCode = "";
    private String scripterImports = "";
    private String scripterDeclarations = "";
    private String scripterExtraFiles = "";

    // File manager (if present)
    private String fileManagerBlock = "";

    // Preservation of raw/unknown tokens (e.g. display flags, worksheet sizes, etc.)
    private final Map<String, String> extraTokens = new LinkedHashMap<>();

    // Constructor
    public CircuitModel() {
    }

    // Getters and setters for simulation parameters

    public double getSimulationDuration() {
        return simulationDuration;
    }

    public void setSimulationDuration(double simulationDuration) {
        this.simulationDuration = simulationDuration;
    }

    public double getTimeStep() {
        return timeStep;
    }

    public void setTimeStep(double timeStep) {
        this.timeStep = timeStep;
    }

    public double getPreSimulationTime() {
        return preSimulationTime;
    }

    public void setPreSimulationTime(double preSimulationTime) {
        this.preSimulationTime = preSimulationTime;
    }

    public double getPreSimulationTimeStep() {
        return preSimulationTimeStep;
    }

    public void setPreSimulationTimeStep(double preSimulationTimeStep) {
        this.preSimulationTimeStep = preSimulationTimeStep;
    }

    public double getPauseTime() {
        return pauseTime;
    }

    public void setPauseTime(double pauseTime) {
        this.pauseTime = pauseTime;
    }

    public SolverType getSolverType() {
        return solverType;
    }

    public void setSolverType(SolverType solverType) {
        this.solverType = solverType;
    }

    // File metadata getters/setters

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public String getNativeLibraryDir() {
        return nativeLibraryDir;
    }

    public void setNativeLibraryDir(String nativeLibraryDir) {
        this.nativeLibraryDir = nativeLibraryDir;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path != null ? path : "";
    }

    public int getFileVersion() {
        return fileVersion;
    }

    public void setFileVersion(int fileVersion) {
        this.fileVersion = fileVersion;
    }

    public int getUniqueFileId() {
        return uniqueFileId;
    }

    public void setUniqueFileId(int uniqueFileId) {
        this.uniqueFileId = uniqueFileId;
    }

    public String getCreationDate() {
        return creationDate;
    }

    public void setCreationDate(String creationDate) {
        this.creationDate = creationDate;
    }

    // Display settings

    public int getDisplayPixels() {
        return displayPixels;
    }

    public void setDisplayPixels(int displayPixels) {
        this.displayPixels = displayPixels;
    }

    public int getFontSize() {
        return fontSize;
    }

    public void setFontSize(int fontSize) {
        this.fontSize = fontSize;
    }

    public String getFontType() {
        return fontType;
    }

    public void setFontType(String fontType) {
        this.fontType = fontType;
    }

    public int getWindowWidth() {
        return windowWidth;
    }

    public void setWindowWidth(int windowWidth) {
        this.windowWidth = windowWidth;
    }

    public int getWindowHeight() {
        return windowHeight;
    }

    public void setWindowHeight(int windowHeight) {
        this.windowHeight = windowHeight;
    }

    public String getWorksheetSize() {
        return worksheetSize;
    }

    public void setWorksheetSize(String worksheetSize) {
        this.worksheetSize = worksheetSize != null ? worksheetSize : "600x600";
    }

    // Component access

    public List<ComponentData> getCircuitComponents() {
        return circuitComponents;
    }

    public void addCircuitComponent(ComponentData component) {
        component.setFamily("LK");
        circuitComponents.add(component);
    }

    public List<ComponentData> getControlComponents() {
        return controlComponents;
    }

    public void addControlComponent(ComponentData component) {
        component.setFamily("CONTROL");
        controlComponents.add(component);
    }

    public List<ComponentData> getThermalComponents() {
        return thermalComponents;
    }

    public void addThermalComponent(ComponentData component) {
        component.setFamily("THERM");
        thermalComponents.add(component);
    }

    public List<ComponentData> getSpecialComponents() {
        return specialComponents;
    }

    public void addSpecialComponent(ComponentData component) {
        component.setFamily("SPECIAL");
        specialComponents.add(component);
    }

    public List<ComponentData> getAllComponents() {
        List<ComponentData> all = new ArrayList<>(getTotalComponentCount());
        all.addAll(circuitComponents);
        all.addAll(controlComponents);
        all.addAll(thermalComponents);
        all.addAll(specialComponents);
        return Collections.unmodifiableList(all);
    }

    public List<ConnectionData> getConnections() {
        return connections;
    }

    public void addConnection(ConnectionData connection) {
        connections.add(connection);
    }

    // Optimizer parameters

    public Map<String, Double> getOptimizerParameters() {
        return optimizerParameters;
    }

    public void setOptimizerParameter(String name, double value) {
        optimizerParameters.put(name, value);
    }

    public List<String> getOptimizerNames() {
        return optimizerNames;
    }

    public void setOptimizerNames(List<String> optimizerNames) {
        this.optimizerNames = optimizerNames != null ? optimizerNames : new ArrayList<>();
    }

    public List<Double> getOptimizerValues() {
        return optimizerValues;
    }

    public void setOptimizerValues(List<Double> optimizerValues) {
        this.optimizerValues = optimizerValues != null ? optimizerValues : new ArrayList<>();
    }

    // Signal names

    public String[] getDataContainerSignals() {
        return dataContainerSignals;
    }

    public void setDataContainerSignals(String[] dataContainerSignals) {
        this.dataContainerSignals = dataContainerSignals != null ? dataContainerSignals : new String[0];
    }

    // Graph registers

    public List<GraphRegisterData> getGraphRegisters() {
        return graphRegisters;
    }

    public void setGraphRegisters(List<GraphRegisterData> registers) {
        this.graphRegisters.clear();
        if (registers != null) {
            this.graphRegisters.addAll(registers);
        }
    }

    public void addGraphRegister(GraphRegisterData register) {
        if (register != null) {
            this.graphRegisters.add(register);
        }
    }

    // Scripting

    public String getScripterCode() {
        return scripterCode;
    }

    public void setScripterCode(String scripterCode) {
        this.scripterCode = scripterCode != null ? scripterCode : "";
    }

    public String getScripterImports() {
        return scripterImports;
    }

    public void setScripterImports(String scripterImports) {
        this.scripterImports = scripterImports != null ? scripterImports : "";
    }

    public String getScripterDeclarations() {
        return scripterDeclarations;
    }

    public void setScripterDeclarations(String scripterDeclarations) {
        this.scripterDeclarations = scripterDeclarations != null ? scripterDeclarations : "";
    }

    public String getScripterExtraFiles() {
        return scripterExtraFiles;
    }

    public void setScripterExtraFiles(String scripterExtraFiles) {
        this.scripterExtraFiles = scripterExtraFiles != null ? scripterExtraFiles : "";
    }

    // File Manager

    public String getFileManagerBlock() {
        return fileManagerBlock;
    }

    public void setFileManagerBlock(String fileManagerBlock) {
        this.fileManagerBlock = fileManagerBlock != null ? fileManagerBlock : "";
    }

    // Raw / extra tokens

    public Map<String, String> getExtraTokens() {
        return extraTokens;
    }

    public void setExtraToken(String key, String value) {
        extraTokens.put(key, value);
    }

    // Utility methods

    /**
     * Gets the total number of components in the circuit.
     *
     * @return total component count
     */
    public int getTotalComponentCount() {
        return circuitComponents.size() + controlComponents.size() + thermalComponents.size() + specialComponents.size();
    }

    /**
     * Checks if the circuit model has valid simulation parameters.
     *
     * @return true if parameters are valid
     */
    public boolean hasValidSimulationParameters() {
        return simulationDuration > 0 && timeStep > 0 && timeStep < simulationDuration;
    }

    /**
     * Creates an exhaustive deep copy of this circuit model so that independent
     * simulation runs (including parallel virtual threads) share no mutable state.
     *
     * @return a new {@link CircuitModel} with deep-copied components, connections,
     *         arrays, lists, and metadata maps
     */
    public CircuitModel deepCopy() {
        CircuitModel copy = new CircuitModel();
        copy.simulationDuration = this.simulationDuration;
        copy.timeStep = this.timeStep;
        copy.preSimulationTime = this.preSimulationTime;
        copy.preSimulationTimeStep = this.preSimulationTimeStep;
        copy.pauseTime = this.pauseTime;
        copy.solverType = this.solverType;

        copy.filePath = this.filePath;
        copy.nativeLibraryDir = this.nativeLibraryDir;
        copy.fileVersion = this.fileVersion;
        copy.uniqueFileId = this.uniqueFileId;
        copy.creationDate = this.creationDate;
        copy.path = this.path;

        copy.displayPixels = this.displayPixels;
        copy.fontSize = this.fontSize;
        copy.fontType = this.fontType;
        copy.windowWidth = this.windowWidth;
        copy.windowHeight = this.windowHeight;
        copy.worksheetSize = this.worksheetSize;

        for (ComponentData c : this.circuitComponents) {
            copy.circuitComponents.add(c.deepCopy());
        }
        for (ComponentData c : this.controlComponents) {
            copy.controlComponents.add(c.deepCopy());
        }
        for (ComponentData c : this.thermalComponents) {
            copy.thermalComponents.add(c.deepCopy());
        }
        for (ComponentData c : this.specialComponents) {
            copy.specialComponents.add(c.deepCopy());
        }
        for (ConnectionData conn : this.connections) {
            copy.connections.add(conn.deepCopy());
        }

        copy.optimizerParameters.putAll(this.optimizerParameters);
        copy.optimizerNames = new ArrayList<>(this.optimizerNames);
        copy.optimizerValues = new ArrayList<>(this.optimizerValues);

        copy.dataContainerSignals = this.dataContainerSignals.clone();

        // GraphRegisterData is an immutable record with immutable collections.
        copy.graphRegisters.addAll(this.graphRegisters);

        copy.scripterCode = this.scripterCode;
        copy.scripterImports = this.scripterImports;
        copy.scripterDeclarations = this.scripterDeclarations;
        copy.scripterExtraFiles = this.scripterExtraFiles;
        copy.fileManagerBlock = this.fileManagerBlock;

        copy.extraTokens.putAll(this.extraTokens);
        return copy;
    }

    @Override
    public String toString() {
        return "CircuitModel{" +
                "simulationDuration=" + simulationDuration +
                ", timeStep=" + timeStep +
                ", solverType=" + solverType +
                ", circuitComponents=" + circuitComponents.size() +
                ", controlComponents=" + controlComponents.size() +
                ", thermalComponents=" + thermalComponents.size() +
                ", specialComponents=" + specialComponents.size() +
                ", connections=" + connections.size() +
                '}';
    }

    /**
     * Represents a circuit component's data.
     */
    public static class ComponentData {
        private int type;
        private String name;
        private final Map<String, Object> parameters;
        private final int[] position; // x, y coordinates
        private int orientation;
        private String[] terminalXLabels = new String[0];
        private String[] terminalYLabels = new String[0];
        private String[] rawTerminalXLabels = new String[0];
        private String[] rawTerminalYLabels = new String[0];
        private double[] rawParameters = new double[0];
        private String[] parameterStrings = new String[0];
        private String[] nameOpt = new String[0];
        private long uniqueObjectIdentifier;
        private long coupledReferenceID;
        private int enabledShorted = 1;
        private long parentSheetIdentifier;
        private String family = "LK";
        private final List<String> extraLines = new ArrayList<>();

        public ComponentData(int type, String name) {
            this(type, name, 0, 0, 0);
        }

        public ComponentData(int type, String name, int x, int y, int orientation) {
            this.type = type;
            this.name = name != null ? name : "";
            this.parameters = new HashMap<>();
            this.position = new int[]{x, y};
            this.orientation = orientation;
        }

        public int getType() {
            return type;
        }

        public void setType(int type) {
            this.type = type;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name != null ? name : "";
        }

        public Map<String, Object> getParameters() {
            return parameters;
        }

        public void setParameter(String key, Object value) {
            parameters.put(key, value);
            if (value instanceof Number num) {
                if (key.startsWith("param")) {
                    try {
                        int idx = Integer.parseInt(key.substring("param".length()));
                        if (idx >= 0) {
                            applyIndexedSlot(idx, num.doubleValue());
                        }
                    } catch (NumberFormatException ignored) { // ALLOWED: non-numeric param key falls back to semantic slot resolution
                    }
                } else {
                    int slot = resolveSemanticSlot(this, key);
                    if (slot >= 0) {
                        applyIndexedSlot(slot, num.doubleValue());
                    }
                }
            }
        }

        /**
         * Writes a numeric value to a raw parameter slot (growing {@code rawParameters}
         * when needed if it is already non-empty), keeps {@code param<idx>} synchronized,
         * and updates companion/derived slots required by the MNA solver.
         */
        private void applyIndexedSlot(int idx, double val) {
            if ("CONTROL".equals(family) && type == 88) {
                for (Map.Entry<String, Integer> entry : ComponentNamedParams.NATIVE_C_SLOTS.entrySet()) {
                    if (entry.getValue() == idx) {
                        parameters.put(entry.getKey(), val);
                        break;
                    }
                }
            }
            if (rawParameters.length == 0) {
                parameters.put("param" + idx, val);
                return;
            }
            int prevLen = rawParameters.length;
            boolean existed = idx < prevLen;
            double oldVal = existed ? rawParameters[idx] : Double.NaN;
            if (!existed) {
                rawParameters = Arrays.copyOf(rawParameters, idx + 1);
                if ("CONTROL".equals(family) && type == 88) {
                    // Default divider slots (triggerDivider=5, slowDividerM=9) to 1.0 when extending.
                    for (int s = prevLen; s < idx; s++) {
                        if (s == 5 || s == 9) {
                            rawParameters[s] = 1.0;
                        }
                    }
                }
            }
            setRawSlot(idx, val);

            if ("CONTROL".equals(family)) {
                return;
            }
            if (type == 3) { // LK_C
                if (idx == 0) {
                    if (rawParameters.length > 6) setRawSlot(6, val);
                    if (rawParameters.length > 7) setRawSlot(7, val);
                } else if (idx == 1) {
                    if (rawParameters.length > 2) setRawSlot(2, 0.0);
                    if (rawParameters.length > 3) setRawSlot(3, val);
                    if (rawParameters.length > 4) setRawSlot(4, val);
                    if (rawParameters.length > 5) setRawSlot(5, 0.0);
                }
            } else if (type == 2 || type == 12) { // LK_L, LK_LKOP2
                if (idx == 0 && type == 12 && rawParameters.length > 10) {
                    setRawSlot(10, val);
                } else if (idx == 1 && rawParameters.length > 2) {
                    setRawSlot(2, val);
                }
            } else if ((type == 4 || type == 5) && idx == 1) { // LK_U, LK_I
                int srcType = (int) rawParameters[0];
                if ((srcType == 401 || srcType == 0) && rawParameters.length > 7) {
                    setRawSlot(7, val);
                }
                if (srcType == 402 || srcType == 1) {
                    if (rawParameters.length <= 20) {
                        rawParameters = Arrays.copyOf(rawParameters, 21);
                    }
                    setRawSlot(20, val);
                } else if (rawParameters.length > 20) {
                    setRawSlot(20, val);
                }
            } else if (((type == 6 || type == 8 || type == 10 || type == 28) && (idx == 2 || idx == 3))
                    || (type == 7 && (idx == 1 || idx == 2))) {
                // Keep initial dynamic resistance rD in slot 0 aligned if it matched the replaced r_on/r_off
                if (existed && Double.isFinite(oldVal) && rawParameters[0] == oldVal) {
                    setRawSlot(0, val);
                }
            }
        }

        /**
         * Resolves a semantic parameter name (case- and underscore-insensitive) to its
         * raw parameter slot index for the given component, or {@code -1} if unrecognized.
         *
         * @param comp target component metadata
         * @param key  semantic parameter name (e.g. {@code "r_on"}, {@code "u_forward"}, {@code "resistance"})
         * @return zero-based raw parameter slot index, or {@code -1} if unknown
         */
        public static int resolveSemanticSlot(ComponentData comp, String key) {
            if (comp == null || key == null || key.isEmpty()) {
                return -1;
            }
            String norm = key.toLowerCase(Locale.ROOT).replace("_", "");
            int typ = comp.getType();
            String fam = comp.getFamily();

            if ("CONTROL".equalsIgnoreCase(fam)) {
                return switch (typ) {
                    case 4, 1003 -> switch (norm) { // CTRL_SIGNAL_SOURCE
                        case "amplitude", "amplitudeac" -> 1;
                        case "frequency", "freq", "frequenz" -> 2;
                        case "offset", "dcoffset" -> 3;
                        case "phase", "phasedeg" -> 4;
                        case "duty", "tastverhaeltnis", "dutycycle" -> 5;
                        default -> -1;
                    };
                    case 2, 1001 -> switch (norm) { // CTRL_CONST (legacy alias)
                        case "value", "constant" -> 0;
                        default -> -1;
                    };
                    case 3, 1005 -> switch (norm) { // CTRL_CONSTANT (legacy 3, modern 1005)
                        case "value", "constant" -> 0;
                        default -> -1;
                    };
                    case 6, 1004 -> switch (norm) { // CTRL_GAIN
                        case "gain", "k" -> 0;
                        default -> -1;
                    };
                    case 8, 10, 1007 -> switch (norm) { // CTRL_PI
                        case "gain", "kp", "r0" -> 0;
                        case "timeconstant", "ti", "a1" -> 1;
                        default -> -1;
                    };
                    case 88 -> switch (norm) { // C_NATIVE_C_FUNCTION schedule slots
                        case "execmode" -> 3;
                        case "ctrlfreqhz" -> 4;
                        case "triggerdivider" -> 5;
                        case "pipelinedelaysteps" -> 6;
                        case "slowtaskmode" -> 7;
                        case "slowfreqhz" -> 8;
                        case "slowdividerm" -> 9;
                        default -> -1;
                    };
                    default -> -1;
                };
            }

            if ("THERMAL".equals(fam) || typ == 41 || typ == 42 || typ == 43 || typ == 44) {
                return switch (typ) {
                    case 41 -> switch (norm) { // TH_RTH
                        case "resistance", "rth", "thermalresistance" -> 0;
                        default -> -1;
                    };
                    case 42 -> switch (norm) { // TH_CTH
                        case "capacitance", "cth", "thermalcapacitance" -> 0;
                        case "initialtemperature", "tinit" -> 1;
                        default -> -1;
                    };
                    case 43, 44 -> switch (norm) { // TH_TEMP, TH_FLOW
                        case "temperature", "temp", "power", "flow", "amplitude", "value" -> 1;
                        default -> -1;
                    };
                    default -> -1;
                };
            }

            return switch (typ) {
                case 1 -> switch (norm) { // LK_R
                    case "resistance", "r" -> 0;
                    default -> -1;
                };
                case 2, 12 -> switch (norm) { // LK_L, LK_LKOP2
                    case "inductance", "l" -> 0;
                    case "iinit", "initialcurrent", "il0" -> 1;
                    default -> -1;
                };
                case 3 -> switch (norm) { // LK_C
                    case "capacitance", "c" -> 0;
                    case "vinit", "initialvoltage", "uc0" -> 1;
                    default -> -1;
                };
                case 4 -> switch (norm) { // LK_U
                    case "sourcetype" -> 0;
                    case "voltage", "amplitude", "amplitudeac", "v", "u", "udc" -> 1;
                    case "frequency", "freq", "frequenz" -> 2;
                    case "offset", "dcoffset" -> 3;
                    case "phase", "phasedeg" -> 4;
                    default -> -1;
                };
                case 5 -> switch (norm) { // LK_I
                    case "sourcetype" -> 0;
                    case "current", "amplitude", "amplitudeac", "i", "idc" -> 1;
                    case "frequency", "freq", "frequenz" -> 2;
                    case "offset", "dcoffset" -> 3;
                    case "phase", "phasedeg" -> 4;
                    default -> -1;
                };
                case 6, 10, 28 -> switch (norm) { // LK_D, LK_IGBT, LK_MOSFET
                    case "uforward", "uf", "vf", "forwardvoltage" -> 1;
                    case "ron", "rdson", "onresistance" -> typ == 28 || norm.equals("ron") || norm.equals("onresistance") ? 2 : -1;
                    case "roff", "offresistance" -> 3;
                    default -> -1;
                };
                case 7 -> switch (norm) { // LK_S
                    case "initialstate" -> 0;
                    case "ron", "resistance", "onresistance" -> 1;
                    case "roff", "offresistance" -> 2;
                    default -> -1;
                };
                case 8 -> switch (norm) { // LK_THYR
                    case "uforward", "uf", "vf", "forwardvoltage" -> 1;
                    case "ron", "onresistance" -> 2;
                    case "roff", "offresistance" -> 3;
                    case "turnoffdelay", "tq" -> 9;
                    default -> -1;
                };
                case 9 -> switch (norm) { // LK_M
                    case "k", "coupling" -> 0;
                    default -> -1;
                };
                case 15 -> switch (norm) { // LK_MOTOR_PMSM
                    case "fluxlinkage", "psim" -> 7;
                    case "friction" -> 8;
                    case "inertia", "j" -> 9;
                    case "loadtorque" -> 10;
                    case "polepairs", "p" -> 11;
                    case "rs" -> 12;
                    case "ld" -> 13;
                    case "lq" -> 14;
                    case "ia0" -> 15;
                    case "ib0" -> 16;
                    case "omega0" -> 17;
                    case "theta0" -> 18;
                    case "windingconnection" -> 19;
                    case "satmode" -> 20;
                    case "ldsat" -> 21;
                    case "lqsat" -> 22;
                    case "idknee" -> 23;
                    case "iqknee" -> 24;
                    case "crosscoupling" -> 25;
                    case "bemfmode" -> 26;
                    case "h5" -> 27;
                    case "h7" -> 28;
                    case "coggingamp" -> 29;
                    case "coggingorder" -> 30;
                    case "corelossrc" -> 31;
                    case "coulombfriction" -> 32;
                    case "loadtype" -> 33;
                    case "loadk1" -> 34;
                    case "loadk2" -> 35;
                    case "lockmode" -> 36;
                    case "lockangledeg" -> 37;
                    case "lockangleelec" -> 38;
                    case "locktime" -> 39;
                    case "lockholdtorque" -> 40;
                    case "alphacu" -> 41;
                    case "alphapm" -> 42;
                    case "tref" -> 43;
                    case "tstator" -> 44;
                    case "trotor" -> 45;
                    case "loadp0" -> 46;
                    case "loadp1" -> 47;
                    case "loadp2" -> 48;
                    case "loadp3" -> 49;
                    case "loadp4" -> 50;
                    case "loadp5" -> 51;
                    case "loadp6" -> 52;
                    case "loadp7" -> 53;
                    case "loadp8" -> 54;
                    case "thermalpreset" -> 55;
                    case "tamb" -> 56;
                    case "tovertemp" -> 57;
                    case "tdemag" -> 58;
                    case "idemag" -> 59;
                    default -> -1;
                };
                case 23 -> switch (norm) { // LK_TRANS
                    case "n1" -> 0;
                    case "n2" -> 1;
                    case "polarity" -> 2;
                    default -> -1;
                };
                case 33 -> switch (norm) { // LK_BJT
                    case "betaf" -> 1;
                    case "betab" -> 2;
                    case "rbase" -> 3;
                    case "polarity" -> 4;
                    default -> -1;
                };
                default -> -1;
            };
        }

        /**
         * Writes a raw parameter slot and keeps the mirrored {@code param<idx>}
         * map entry consistent: the netlist extraction merges both sources and
         * would otherwise read a stale named value after a semantic override.
         */
        private void setRawSlot(int index, double value) {
            rawParameters[index] = value;
            parameters.put("param" + index, value);
        }

        public double[] getRawParameters() {
            if (rawParameters.length == 0 && !parameters.isEmpty()) {
                List<Double> list = new ArrayList<>();
                int idx = 0;
                while (parameters.containsKey("param" + idx)) {
                    Object val = parameters.get("param" + idx);
                    list.add(val instanceof Number n ? n.doubleValue() : Double.NaN);
                    idx++;
                }
                if (list.isEmpty()) {
                    String semanticKey = resolveParameterKey(type);
                    if (parameters.containsKey(semanticKey)) {
                        Object val = parameters.get(semanticKey);
                        list.add(val instanceof Number n ? n.doubleValue() : 0.0);
                    }
                }
                if (!list.isEmpty()) {
                    return list.stream().mapToDouble(Double::doubleValue).toArray();
                }
            }
            return rawParameters;
        }

        public void setRawParameters(double[] rawParameters) {
            int oldLen = this.rawParameters != null ? this.rawParameters.length : 0;
            this.rawParameters = rawParameters != null ? rawParameters : new double[0];
            for (int i = 0; i < this.rawParameters.length; i++) {
                parameters.put("param" + i, this.rawParameters[i]);
            }
            for (int i = this.rawParameters.length; i < oldLen; i++) {
                parameters.remove("param" + i);
            }
        }

        public String[] getParameterStrings() {
            return parameterStrings;
        }

        public void setParameterStrings(String[] parameterStrings) {
            this.parameterStrings = parameterStrings != null ? parameterStrings : new String[0];
        }

        public String[] getNameOpt() {
            return nameOpt;
        }

        public void setNameOpt(String[] nameOpt) {
            this.nameOpt = nameOpt != null ? nameOpt : new String[0];
        }

        public int[] getPosition() {
            return position;
        }

        public int getOrientation() {
            return orientation;
        }

        public void setOrientation(int orientation) {
            this.orientation = orientation;
        }

        public String[] getTerminalXLabels() {
            return terminalXLabels;
        }

        public void setTerminalXLabels(String[] terminalXLabels) {
            this.terminalXLabels = terminalXLabels != null ? terminalXLabels : new String[0];
        }

        public String[] getTerminalYLabels() {
            return terminalYLabels;
        }

        public void setTerminalYLabels(String[] terminalYLabels) {
            this.terminalYLabels = terminalYLabels != null ? terminalYLabels : new String[0];
        }

        public String[] getRawTerminalXLabels() {
            return rawTerminalXLabels.length > 0 ? rawTerminalXLabels : terminalXLabels;
        }

        public void setRawTerminalXLabels(String[] rawTerminalXLabels) {
            this.rawTerminalXLabels = rawTerminalXLabels != null ? rawTerminalXLabels : new String[0];
        }

        public String[] getRawTerminalYLabels() {
            return rawTerminalYLabels.length > 0 ? rawTerminalYLabels : terminalYLabels;
        }

        public void setRawTerminalYLabels(String[] rawTerminalYLabels) {
            this.rawTerminalYLabels = rawTerminalYLabels != null ? rawTerminalYLabels : new String[0];
        }

        public long getUniqueObjectIdentifier() {
            return uniqueObjectIdentifier;
        }

        public void setUniqueObjectIdentifier(long uniqueObjectIdentifier) {
            this.uniqueObjectIdentifier = uniqueObjectIdentifier;
        }

        /**
         * Unique object identifier of the coupled partner component, e.g. the
         * power component a CONTROL gate/voltmeter block is attached to
         * ({@code coupledReferenceID[]} in the .ipes file); 0 = not coupled.
         */
        public long getCoupledReferenceID() {
            return coupledReferenceID;
        }

        public void setCoupledReferenceID(long coupledReferenceID) {
            this.coupledReferenceID = coupledReferenceID;
        }

        public int getEnabledShorted() {
            return enabledShorted;
        }

        public void setEnabledShorted(int enabledShorted) {
            this.enabledShorted = enabledShorted;
        }

        public long getParentSheetIdentifier() {
            return parentSheetIdentifier;
        }

        public void setParentSheetIdentifier(long parentSheetIdentifier) {
            this.parentSheetIdentifier = parentSheetIdentifier;
        }

        public String getFamily() {
            return family;
        }

        public void setFamily(String family) {
            this.family = family != null ? family : "LK";
        }

        public List<String> getExtraLines() {
            return extraLines;
        }

        public void addExtraLine(String line) {
            if (line != null) {
                extraLines.add(line);
            }
        }

        /**
         * Creates a deep copy of this component with independent copies of all
         * mutable arrays, lists, and parameter maps.
         *
         * @return an isolated deep copy of this {@link ComponentData}
         */
        public ComponentData deepCopy() {
            ComponentData copy = new ComponentData(this.type, this.name, this.position[0], this.position[1], this.orientation);
            for (Map.Entry<String, Object> entry : this.parameters.entrySet()) {
                copy.parameters.put(entry.getKey(), deepCopyValue(entry.getValue()));
            }
            copy.terminalXLabels = this.terminalXLabels != null ? this.terminalXLabels.clone() : null;
            copy.terminalYLabels = this.terminalYLabels != null ? this.terminalYLabels.clone() : null;
            copy.rawTerminalXLabels = this.rawTerminalXLabels != null ? this.rawTerminalXLabels.clone() : null;
            copy.rawTerminalYLabels = this.rawTerminalYLabels != null ? this.rawTerminalYLabels.clone() : null;
            copy.rawParameters = this.rawParameters != null ? this.rawParameters.clone() : null;
            copy.parameterStrings = this.parameterStrings != null ? this.parameterStrings.clone() : null;
            copy.nameOpt = this.nameOpt != null ? this.nameOpt.clone() : null;
            copy.uniqueObjectIdentifier = this.uniqueObjectIdentifier;
            copy.coupledReferenceID = this.coupledReferenceID;
            copy.enabledShorted = this.enabledShorted;
            copy.parentSheetIdentifier = this.parentSheetIdentifier;
            copy.family = this.family;
            copy.extraLines.addAll(this.extraLines);
            return copy;
        }

        private static Object deepCopyValue(Object value) {
            if (value == null || value instanceof Number || value instanceof String
                    || value instanceof Boolean || value instanceof Enum<?>) {
                return value;
            }
            if (value instanceof double[] arr) {
                return arr.clone();
            }
            if (value instanceof float[] arr) {
                return arr.clone();
            }
            if (value instanceof int[] arr) {
                return arr.clone();
            }
            if (value instanceof long[] arr) {
                return arr.clone();
            }
            if (value instanceof boolean[] arr) {
                return arr.clone();
            }
            if (value instanceof String[] arr) {
                return arr.clone();
            }
            if (value instanceof Object[] arr) {
                Object[] cloned = arr.clone();
                for (int i = 0; i < cloned.length; i++) {
                    cloned[i] = deepCopyValue(cloned[i]);
                }
                return cloned;
            }
            if (value instanceof List<?> list) {
                List<Object> copied = new ArrayList<>(list.size());
                for (Object item : list) {
                    copied.add(deepCopyValue(item));
                }
                return copied;
            }
            if (value instanceof Map<?, ?> map) {
                Map<Object, Object> copied = new LinkedHashMap<>(map.size());
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    copied.put(e.getKey(), deepCopyValue(e.getValue()));
                }
                return copied;
            }
            if (value instanceof java.util.Set<?> set) {
                java.util.Set<Object> copied = new java.util.LinkedHashSet<>(set.size());
                for (Object item : set) {
                    copied.add(deepCopyValue(item));
                }
                return copied;
            }
            return value;
        }

        @Override
        public String toString() {
            return "ComponentData{type=" + type + ", name='" + name + "', family='" + family + "'}";
        }

        /**
         * Returns the semantic parameter key for the primary value of a component,
         * accounting for family so legacy CONTROL type 3 resolves to {@code "value"}
         * rather than {@code "capacitance"}.
         */
        public static String resolveParameterKey(ComponentData comp) {
            if (comp == null) {
                return "value";
            }
            if ("CONTROL".equalsIgnoreCase(comp.getFamily())) {
                return switch (comp.getType()) {
                    case 4, 1004 -> "amplitude";
                    case 7, 1006 -> "gain";
                    default -> "value";
                };
            }
            return resolveParameterKey(comp.getType());
        }

        /**
         * Returns the semantic parameter key for the primary value of a component type.
         */
        public static String resolveParameterKey(int type) {
            return switch (type) {
                case 1 -> "resistance";     // LK_R
                case 2 -> "inductance";     // LK_L
                case 3 -> "capacitance";    // LK_C
                case 4 -> "amplitude";      // LK_U voltage source
                case 5 -> "amplitude";      // LK_I current source
                case 6 -> "forwardVoltage"; // LK_D diode
                case 7 -> "resistance";     // LK_S ideal switch (on-resistance)
                default -> "value";
            };
        }
    }

    /**
     * Represents a connection between components.
     */
    public static class ConnectionData {
        private final String type; // LK, CONTROL, THERMAL
        private int[][] points;
        private String label = "";
        private long uniqueObjectIdentifier;
        private int enabledShorted = 1;
        private long parentSheetIdentifier;
        private int connectorType;

        public ConnectionData(String type, int[][] points) {
            this.type = type != null ? type : "LK";
            this.points = points != null ? points : new int[0][2];
        }

        public String getType() {
            return type;
        }

        public int[][] getPoints() {
            return points;
        }

        public void setPoints(int[][] points) {
            this.points = points != null ? points : new int[0][2];
        }

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label != null ? label : "";
        }

        public long getUniqueObjectIdentifier() {
            return uniqueObjectIdentifier;
        }

        public void setUniqueObjectIdentifier(long uniqueObjectIdentifier) {
            this.uniqueObjectIdentifier = uniqueObjectIdentifier;
        }

        public int getEnabledShorted() {
            return enabledShorted;
        }

        public void setEnabledShorted(int enabledShorted) {
            this.enabledShorted = enabledShorted;
        }

        public long getParentSheetIdentifier() {
            return parentSheetIdentifier;
        }

        public void setParentSheetIdentifier(long parentSheetIdentifier) {
            this.parentSheetIdentifier = parentSheetIdentifier;
        }

        public int getConnectorType() {
            return connectorType;
        }

        public void setConnectorType(int connectorType) {
            this.connectorType = connectorType;
        }

        /**
         * Creates a deep copy of this connection, including a row-by-row clone
         * of the polyline {@code points} matrix.
         *
         * @return an isolated deep copy of this {@link ConnectionData}
         */
        public ConnectionData deepCopy() {
            int[][] copiedPoints = new int[this.points.length][];
            for (int i = 0; i < this.points.length; i++) {
                copiedPoints[i] = this.points[i] != null ? this.points[i].clone() : null;
            }
            ConnectionData copy = new ConnectionData(this.type, copiedPoints);
            copy.label = this.label;
            copy.uniqueObjectIdentifier = this.uniqueObjectIdentifier;
            copy.enabledShorted = this.enabledShorted;
            copy.parentSheetIdentifier = this.parentSheetIdentifier;
            copy.connectorType = this.connectorType;
            return copy;
        }

        @Override
        public String toString() {
            return "ConnectionData{type='" + type + "', points=" + points.length + "}";
        }
    }
}
