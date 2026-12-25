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
package gecko.core.circuit.netlist;

import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.parameters.BjtParameters;
import gecko.core.circuit.parameters.InductorParameters;
import gecko.core.circuit.parameters.ResistorParameters;
import gecko.core.circuit.parameters.SourceParameters;
import gecko.core.circuit.parameters.TransformerParameters;
import gecko.core.io.CircuitModel;

import java.util.*;
import java.util.stream.Stream;

/**
 * Factory class for building CircuitNetlist from various sources.
 *
 * <p>Bridges the gap between circuit file parsing (CircuitModel) and simulation
 * (CircuitNetlist/INetList). Provides static factory methods to construct netlists
 * with proper initialization of MNA (Modified Nodal Analysis) data structures.</p>
 */
public class NetlistBuilder {

    private NetlistBuilder() {
        // Utility class - not instantiable
    }

    private record GridPoint(int x, int y) {}

    private static class DisjointSet<T> {
        private final Map<T, T> parent = new HashMap<>();

        public T find(T item) {
            parent.putIfAbsent(item, item);
            if (!parent.get(item).equals(item)) {
                parent.put(item, find(parent.get(item)));
            }
            return parent.get(item);
        }

        public void union(T a, T b) {
            T rootA = find(a);
            T rootB = find(b);
            if (!rootA.equals(rootB)) {
                parent.put(rootA, rootB);
            }
        }
    }

    /**
     * Build a simple CircuitNetlist for testing with given dimensions.
     */
    public static CircuitNetlist buildEmpty(
            int nodeCount, int voltageSourceCount, int elementCount) {

        if (nodeCount < 0) {
            throw new IllegalArgumentException("nodeCount must be non-negative, got: " + nodeCount);
        }
        if (voltageSourceCount < 0) {
            throw new IllegalArgumentException("voltageSourceCount must be non-negative, got: " + voltageSourceCount);
        }
        if (elementCount < 0) {
            throw new IllegalArgumentException("elementCount must be non-negative, got: " + elementCount);
        }

        CircuitTypCore[] types = new CircuitTypCore[elementCount];
        int[] nodeX = new int[elementCount];
        int[] nodeY = new int[elementCount];
        int[] voltageSourceNr = new int[elementCount];
        double[][] params = new double[elementCount][];

        for (int i = 0; i < elementCount; i++) {
            types[i] = CircuitTypCore.LK_R;  // Default to resistor
            nodeX[i] = 0;                     // Connected to ground
            nodeY[i] = 0;                     // Connected to ground
            voltageSourceNr[i] = -1;          // Not a voltage source
            params[i] = new double[1];        // Single parameter array
            params[i][0] = 0.0;               // Zero resistance
        }

        CircuitNetlist netlist = new CircuitNetlist();
        netlist.initNetlist(types, nodeX, nodeY, voltageSourceNr, params,
                            nodeCount > 0 ? nodeCount - 1 : 0,  // maxNodeIndex
                            voltageSourceCount,                   // maxVoltageSourceIndex
                            elementCount);

        return netlist;
    }

    /**
     * Build a CircuitNetlist from a parsed CircuitModel.
     */
    public static CircuitNetlist buildFromCircuitModel(CircuitModel model) {
        if (model == null) {
            return buildEmpty(0, 0, 0);
        }

        List<CircuitModel.ComponentData> allComponents = new ArrayList<>();
        allComponents.addAll(model.getCircuitComponents());
        allComponents.addAll(model.getThermalComponents());
        // Control-domain blocks are deliberately excluded: their file type numbers
        // come from a separate CONTROL namespace (e.g. typ 1 = VOLT probe) and would
        // collide with LK type numbers (typ 1 = resistor), creating phantom elements.

        if (allComponents.isEmpty()) {
            return buildEmpty(0, 0, 0);
        }

        // Ideal transformers (type 23) expand into their hidden-subcircuit
        // winding pair before any topology work, so every build path sees
        // ordinary two-terminal elements. The winding pairs are registered as
        // VCVS + z-current-mirror couplings on the finished netlist.
        // Mutual-inductance couplers (type 9) are declared between existing
        // coupled inductors and are registered on the finished netlist.
        TransformerExpansion expansion = expandIdealTransformers(allComponents);
        allComponents = expansion.components();
        List<CircuitModel.ComponentData> mutualCouplers = new ArrayList<>();
        for (CircuitModel.ComponentData comp : allComponents) {
            if (comp.getType() == CircuitTypCore.LK_M.getTypeNumber()) {
                mutualCouplers.add(comp);
            }
        }

        List<CircuitModel.ComponentData> branchComponents = new ArrayList<>();
        for (CircuitModel.ComponentData comp : allComponents) {
            if (!isNonBranchComponent(comp.getType())) {
                branchComponents.add(comp);
            }
        }

        if (branchComponents.isEmpty()) {
            return buildEmpty(0, 0, 0);
        }

        List<CircuitModel.ConnectionData> connections = model.getConnections();
        boolean hasWires = hasSchematicWires(connections);

        // Count how many terminals have real (non-sentinel) net labels from classic file export
        long explicitLabelCount = allComponents.stream()
                .flatMap(c -> Stream.concat(Arrays.stream(c.getTerminalXLabels()), Arrays.stream(c.getTerminalYLabels())))
                .filter(NetlistBuilder::isValidLabel)
                .count();

        // If circuit has explicit terminal labels on components (from classic GeckoCIRCUITS file export)
        // or complex-pin components, use label matching with series terminal coordinate sharing
        if (explicitLabelCount > 0) {
            return buildFromComponentsWithLabels(allComponents, connections, expansion.pairs(), mutualCouplers);
        }

        boolean hasPlacedPositions = allComponents.stream().anyMatch(c -> {
            int[] pos = c.getPosition();
            return (pos != null && pos.length >= 2 && (pos[0] != 0 || pos[1] != 0)) || c.getOrientation() != 0;
        });

        if (hasWires || hasPlacedPositions) {
            return buildFromWiresAndComponents(allComponents, connections, expansion.pairs(), mutualCouplers);
        }

        return buildWithEstimatedDimensions(allComponents);
    }

    /** Result of the ideal-transformer component expansion. */
    private record TransformerExpansion(
            List<CircuitModel.ComponentData> components,
            List<WindingPair> pairs) {
    }

    /** One expanded transformer: primary/secondary synthetic windings + ratio gain. */
    private record WindingPair(
            CircuitModel.ComponentData prim,
            CircuitModel.ComponentData sec,
            double gain) {
    }

    /**
     * Classic {@code TerminalRelativePosition.getPointFromDirection}: rotates a
     * component-relative pin offset (posX, posY with posY pointing "up") into
     * grid coordinates for the component's orientation.
     */
    private static GridPoint rotatePinOffset(CircuitModel.ComponentData comp, int posX, int posY) {
        int cx = comp.getPosition() != null && comp.getPosition().length >= 2 ? comp.getPosition()[0] : 0;
        int cy = comp.getPosition() != null && comp.getPosition().length >= 2 ? comp.getPosition()[1] : 0;
        int orient = comp.getOrientation() != 0 ? comp.getOrientation() : ComponentTerminals.NORTH_SOUTH;
        return switch (orient) {
            case ComponentTerminals.EAST_WEST -> new GridPoint(cx + posY, cy + posX);
            case ComponentTerminals.SOUTH_NORTH -> new GridPoint(cx - posX, cy + posY);
            case ComponentTerminals.WEST_EAST -> new GridPoint(cx - posY, cy - posX);
            default -> new GridPoint(cx + posX, cy - posY); // NORTH_SOUTH
        };
    }

    /**
     * Terminal points for components with more than two pins. BJT:
     * collector = two-port input, base = classic offset (-2, 0), emitter =
     * two-port output.
     */
    private static GridPoint[] computeComponentTerminalsAny(CircuitModel.ComponentData comp) {
        if (comp.getType() == CircuitTypCore.LK_BJT.getTypeNumber()) {
            GridPoint[] ce = computeComponentTerminals(comp);
            return new GridPoint[]{ce[0], rotatePinOffset(comp, -2, 0), ce[1]};
        }
        if (comp.getType() == CircuitTypCore.LK_OPV1.getTypeNumber()) {
            return new GridPoint[]{
                    rotatePinOffset(comp, 1, 2),
                    rotatePinOffset(comp, -1, 2),
                    rotatePinOffset(comp, 0, -2)
            };
        }
        if (comp.getType() == CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber()
                || comp.getType() == CircuitTypCore.LK_MOTOR_IMA.getTypeNumber()
                || comp.getType() == CircuitTypCore.LK_MOTOR_IMC.getTypeNumber()
                || comp.getType() == CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber()) {
            final GridPoint pU = rotatePinOffset(comp, -2, 1);
            final GridPoint pV = rotatePinOffset(comp, -2, 0);
            final GridPoint pW = rotatePinOffset(comp, -2, -1);
            final double[] mp = gecko.core.machine.PmsmParameters.extractArray(comp);
            if (gecko.core.machine.PmsmParameters.windingConnection(mp)
                    == gecko.core.machine.WindingConnection.STAR_NEUTRAL) {
                return new GridPoint[]{pU, pV, pW, rotatePinOffset(comp, 2, 0)};
            }
            return new GridPoint[]{pU, pV, pW};
        }
        if (comp.getType() == CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber()
                || comp.getType() == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()) {
            final GridPoint pU = rotatePinOffset(comp, -2, 1);
            final GridPoint pV = rotatePinOffset(comp, -2, 0);
            final GridPoint pW = rotatePinOffset(comp, -2, -1);
            final GridPoint pFp = rotatePinOffset(comp, 2, 1);
            final GridPoint pFm = rotatePinOffset(comp, 2, -1);
            final double[] mp = gecko.core.machine.SynchronousMachineParameters.extractArray(comp);
            if (gecko.core.machine.SynchronousMachineParameters.windingConnection(mp)
                    == gecko.core.machine.WindingConnection.STAR_NEUTRAL) {
                return new GridPoint[]{pU, pV, pW, pFp, pFm, rotatePinOffset(comp, 2, 0)};
            }
            return new GridPoint[]{pU, pV, pW, pFp, pFm};
        }
        if (comp.getType() == CircuitTypCore.LK_MOTOR.getTypeNumber()
                && gecko.core.machine.DcMachineParameters.isFourPinSeparate(comp)) {
            return new GridPoint[]{
                    rotatePinOffset(comp, -2, 1),
                    rotatePinOffset(comp, -2, -1),
                    rotatePinOffset(comp, 2, 1),
                    rotatePinOffset(comp, 2, -1)
            };
        }
        if (comp.getType() == CircuitTypCore.LK_INV_AVG.getTypeNumber()) {
            return new GridPoint[]{
                    rotatePinOffset(comp, -2, 1),
                    rotatePinOffset(comp, -2, -1),
                    rotatePinOffset(comp, 2, 1),
                    rotatePinOffset(comp, 2, 0),
                    rotatePinOffset(comp, 2, -1)
            };
        }
        return computeComponentTerminals(comp);
    }

    /** First positive value from the parameter map ("param<idx>"), else dflt. */
    private static double positiveParameter(CircuitModel.ComponentData comp, int idx, double dflt) {
        Object v = comp.getParameters().get("param" + idx);
        double d = v instanceof Number n ? n.doubleValue() : 0.0;
        return d != 0.0 ? d : dflt;
    }

    /**
     * Replaces every ideal transformer (classic LK_TRANS) with its
     * hidden subcircuit: two two-terminal voltage-source windings placed so
     * their pins coincide with the transformer's four schematic pins for any
     * orientation. The primary is an LK_U with the controlled-source type
     * (its voltage follows the secondary through a VCVS coupling), the
     * secondary an LK_TRANS-expanded winding whose current mirrors the
     * primary's.
     */
    private static TransformerExpansion expandIdealTransformers(
            List<CircuitModel.ComponentData> components) {
        List<CircuitModel.ComponentData> result = new ArrayList<>(components.size());
        List<WindingPair> pairs = new ArrayList<>();
        // Synthetic winding uids start above every real uid so they can never
        // collide with a component's own uniqueObjectIdentifier (probe/gate
        // references resolve by uid and first-match wins).
        long syntheticUid = nextSyntheticUid(components);
        for (CircuitModel.ComponentData comp : components) {
            if (comp.getType() != CircuitTypCore.LK_TRANS.getTypeNumber()) {
                result.add(comp);
                continue;
            }

            double n1 = positiveParameter(comp, TransformerParameters.INDEX_N1, TransformerParameters.DEFAULT_N1);
            double n2 = positiveParameter(comp, TransformerParameters.INDEX_N2, TransformerParameters.DEFAULT_N2);
            double polarity = comp.getParameters().get("param" + TransformerParameters.INDEX_POLARITY) instanceof Number p
                    ? p.doubleValue() : TransformerParameters.DEFAULT_POLARITY;
            if (polarity == 0.0) {
                polarity = TransformerParameters.DEFAULT_POLARITY;
            }
            double gain = polarity * n1 / n2;

            int x = comp.getPosition() != null && comp.getPosition().length >= 2 ? comp.getPosition()[0] : 0;
            int y = comp.getPosition() != null && comp.getPosition().length >= 2 ? comp.getPosition()[1] : 0;
            int orient = comp.getOrientation() != 0 ? comp.getOrientation() : ComponentTerminals.NORTH_SOUTH;

            // Winding placements per orientation: the primary pins are the two
            // XIN pins (one 2-port pitch left of center), the secondary pins
            // the two YOUT pins (one pitch right of center).
            int primX, primY, primOrient, secX, secY, secOrient;
            switch (orient) {
                case ComponentTerminals.SOUTH_NORTH:
                    primX = x + 1; primY = y; primOrient = ComponentTerminals.SOUTH_NORTH;
                    secX = x - 1; secY = y; secOrient = ComponentTerminals.SOUTH_NORTH;
                    break;
                case ComponentTerminals.EAST_WEST:
                    primX = x; primY = y - 1; primOrient = ComponentTerminals.EAST_WEST;
                    secX = x; secY = y + 1; secOrient = ComponentTerminals.EAST_WEST;
                    break;
                case ComponentTerminals.WEST_EAST:
                    primX = x; primY = y + 1; primOrient = ComponentTerminals.WEST_EAST;
                    secX = x; secY = y - 1; secOrient = ComponentTerminals.WEST_EAST;
                    break;
                default: // NORTH_SOUTH
                    primX = x - 1; primY = y; primOrient = ComponentTerminals.NORTH_SOUTH;
                    secX = x + 1; secY = y; secOrient = ComponentTerminals.NORTH_SOUTH;
                    break;
            }

            String[] xLabels = comp.getTerminalXLabels();
            String[] yLabels = comp.getTerminalYLabels();
            String xl0 = xLabels.length > 0 ? xLabels[0] : "";
            String xl1 = xLabels.length > 1 ? xLabels[1] : "";
            String yl0 = yLabels.length > 0 ? yLabels[0] : "";
            String yl1 = yLabels.length > 1 ? yLabels[1] : "";

            // Primary: LK_U with QUELLE_VOLTAGECONTROLLED_DIRECTLY — its
            // b-side stays zero; the winding voltage comes from the VCVS
            // coupling sensing the secondary.
            CircuitModel.ComponentData prim = new CircuitModel.ComponentData(
                    CircuitTypCore.LK_U.getTypeNumber(), comp.getName() + " prim", primX, primY, primOrient);
            prim.setRawParameters(new double[21]);
            prim.setParameter("param" + SourceParameters.INDEX_SOURCE_TYPE, (double) SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY);
            prim.setParameter("param14", 0.0);
            prim.setTerminalXLabels(new String[]{xl0});
            prim.setTerminalYLabels(new String[]{xl1});

            // Secondary: LK_TRANS — carries the z-current (KCL column) with
            // no z-row voltage equation; mirrored onto the primary current.
            CircuitModel.ComponentData sec = new CircuitModel.ComponentData(
                    CircuitTypCore.LK_TRANS.getTypeNumber(), comp.getName() + " sec", secX, secY, secOrient);
            sec.setRawParameters(new double[21]);
            sec.setTerminalXLabels(new String[]{yl0});
            sec.setTerminalYLabels(new String[]{yl1});

            long origUid = comp.getUniqueObjectIdentifier();
            prim.setUniqueObjectIdentifier(origUid != 0 ? origUid : syntheticUid++);
            sec.setUniqueObjectIdentifier(syntheticUid++);

            result.add(prim);
            result.add(sec);
            pairs.add(new WindingPair(prim, sec, gain));
        }
        return new TransformerExpansion(result, pairs);
    }

    /**
     * Assembles and returns the finished netlist: init, island reference
     * pinning, build warnings, couplings, and element uids (branch components
     * followed by any synthetic expansion elements).
     */
    private static CircuitNetlist finishNetlist(
            CircuitTypCore[] types, int[] nodeX, int[] nodeY, int[] voltageSourceNumbers,
            double[][] params, int maxNodeIndex, int voltageSourceCount, int elementCount,
            List<String> buildWarnings,
            List<CircuitModel.ComponentData> branchComponents, int regularElementCount,
            long[] extraUids,
            String[] extraNames,
            List<int[]> vccsPairs, List<Double> vccsGains,
            List<WindingPair> windingPairs,
            List<CircuitModel.ComponentData> mutualCouplers,
            boolean hasExplicitGround) {
        CircuitNetlist netlist = new CircuitNetlist();
        netlist.initNetlist(types, nodeX, nodeY, voltageSourceNumbers, params,
                maxNodeIndex, voltageSourceCount, elementCount);
        netlist.setSingularityEntries(calculateSingularityEntries(maxNodeIndex, elementCount, nodeX, nodeY, types, voltageSourceNumbers));
        for (int i = 0; i < vccsPairs.size(); i++) {
            netlist.registerVccs(vccsPairs.get(i)[0], vccsPairs.get(i)[1], vccsGains.get(i));
        }
        for (WindingPair wp : windingPairs) {
            int pi = branchComponents.indexOf(wp.prim());
            int si = branchComponents.indexOf(wp.sec());
            if (pi >= 0 && si >= 0) {
                netlist.registerVcvs(pi, si, wp.gain());
                netlist.registerZCurrentMirror(si, pi, wp.gain());
            }
        }
        long[] uids = new long[elementCount];
        for (int i = 0; i < regularElementCount && i < elementCount; i++) {
            uids[i] = branchComponents.get(i).getUniqueObjectIdentifier();
        }
        for (int i = 0; i < extraUids.length && regularElementCount + i < elementCount; i++) {
            uids[regularElementCount + i] = extraUids[i];
        }
        netlist.setElementUids(uids);
        String[] names = new String[elementCount];
        for (int i = 0; i < regularElementCount && i < elementCount; i++) {
            names[i] = branchComponents.get(i).getName();
        }
        if (extraNames != null) {
            for (int i = 0; i < extraNames.length && regularElementCount + i < elementCount; i++) {
                names[regularElementCount + i] = extraNames[i];
            }
        }
        netlist.setElementNames(names);

        // DRC: Detect branch components that are short-circuited across their terminals (Task 1.1)
        for (int i = 0; i < regularElementCount && i < elementCount; i++) {
            CircuitModel.ComponentData comp = branchComponents.get(i);
            CircuitTypCore typ = types[i];
            if (nodeX[i] == nodeY[i] && !typ.isThermal() && !typ.isReluctance() && typ != CircuitTypCore.LK_GLOBAL_TERMINAL) {
                buildWarnings.add("DRC: Branch component '" + comp.getName() + "' ("
                        + typ.name() + ") has both terminals connected to node " + nodeX[i]
                        + "; the component is short-circuited across itself.");
            }
        }

        // DRC: Detect floating unreferenced sub-circuits (Task 1.2)
        DisjointSet<Integer> electricalDs = new DisjointSet<>();
        for (int i = 0; i <= maxNodeIndex; i++) {
            electricalDs.find(i);
        }
        for (int i = 0; i < regularElementCount && i < elementCount; i++) {
            CircuitTypCore typ = types[i];
            if (!typ.isThermal() && !typ.isReluctance() && typ != CircuitTypCore.LK_GLOBAL_TERMINAL) {
                if (nodeX[i] >= 0 && nodeX[i] <= maxNodeIndex && nodeY[i] >= 0 && nodeY[i] <= maxNodeIndex) {
                    electricalDs.union(nodeX[i], nodeY[i]);
                }
            }
        }
        int electricalRoot0 = electricalDs.find(0);

        Map<Integer, List<Integer>> islandComponents = new LinkedHashMap<>();
        Map<Integer, Boolean> islandHasVoltageRef = new HashMap<>();

        for (int i = 0; i < regularElementCount && i < elementCount; i++) {
            CircuitTypCore typ = types[i];
            if (!typ.isThermal() && !typ.isReluctance() && typ != CircuitTypCore.LK_GLOBAL_TERMINAL) {
                int node = nodeX[i] >= 0 && nodeX[i] <= maxNodeIndex ? nodeX[i]
                        : (nodeY[i] >= 0 && nodeY[i] <= maxNodeIndex ? nodeY[i] : -1);
                if (node >= 0) {
                    int r = electricalDs.find(node);
                    islandComponents.computeIfAbsent(r, k -> new ArrayList<>()).add(i);
                    boolean isVRef = (voltageSourceNumbers != null && voltageSourceNumbers[i] > 0)
                            || typ.requiresVoltageSourceHandling()
                            || typ == CircuitTypCore.LK_U;
                    if (isVRef) {
                        islandHasVoltageRef.put(r, true);
                    }
                }
            }
        }

        for (Map.Entry<Integer, List<Integer>> entry : islandComponents.entrySet()) {
            int root = entry.getKey();
            List<Integer> compIndices = entry.getValue();
            if (compIndices.size() < 2) {
                continue;
            }
            boolean hasVRef = islandHasVoltageRef.getOrDefault(root, false);
            boolean connectsToGround = hasExplicitGround && (root == electricalRoot0);

            if (!connectsToGround && !hasVRef) {
                String compName = branchComponents.get(compIndices.get(0)).getName();
                buildWarnings.add("DRC_FLOATING_GROUND: Sub-circuit containing '" + compName
                        + "' has no connection to ground (node 0) and no voltage reference; potentials are indeterminate.");
            }
        }

        registerMutualCouplers(netlist, mutualCouplers, buildWarnings);
        // Coupler registration appends its drop warnings to buildWarnings, so
        // the copy into the netlist must happen after it, not before.
        buildWarnings.forEach(netlist::addBuildWarning);
        return netlist;
    }

    /**
     * Registers the classic mutual-inductance couplers (type 9): each declares
     * k between two coupled inductors, identified by their unique object ids
     * (raw parameters 1 and 2). M = k * sqrt(L1 * L2) lands in the solver's
     * z-row cross terms.
     *
     * <p>Legacy classic files (pre-uid export) store classic-internal indices
     * in the raw slots, which never resolve; those carry the two coupled
     * winding names in parameterString slots 0 and 1, so name lookup serves
     * as the fallback.</p>
     */
    private static void registerMutualCouplers(CircuitNetlist netlist,
                                               List<CircuitModel.ComponentData> mutualCouplers,
                                               List<String> buildWarnings) {
        for (CircuitModel.ComponentData coupler : mutualCouplers) {
            double[] raw = coupler.getRawParameters();
            String[] names = coupler.getParameterStrings();
            boolean hasStringRefs = names != null && names.length >= 2
                    && names[0] != null && !names[0].isBlank()
                    && names[1] != null && !names[1].isBlank();
            if (raw == null || raw.length < 1 || (raw.length < 3 && !hasStringRefs)) {
                buildWarnings.add("Component '" + coupler.getName()
                        + "' (mutual inductance) carries no inductor references (needs k and two ids) and is ignored");
                continue;
            }
            double k = raw[0];
            int idx1 = raw.length > 1 ? netlist.indexOfUid((long) raw[1]) : -1;
            int idx2 = raw.length > 2 ? netlist.indexOfUid((long) raw[2]) : -1;
            if (idx1 < 0 || idx2 < 0) {
                // Legacy export or string-coupled coupler: the winding names in
                // parameterString[] identify the pair.
                String name1 = names != null && names.length > 0 ? stripLabelPrefix(names[0]) : "";
                String name2 = names != null && names.length > 1 ? stripLabelPrefix(names[1]) : "";
                if (idx1 < 0 && !name1.isEmpty()) {
                    idx1 = netlist.indexOfElementName(name1);
                }
                if (idx2 < 0 && !name2.isEmpty()) {
                    idx2 = netlist.indexOfElementName(name2);
                }
            }
            if (k <= 0 || k > 1 || idx1 < 0 || idx2 < 0
                    || netlist.getType(idx1) != CircuitTypCore.LK_LKOP2
                    || netlist.getType(idx2) != CircuitTypCore.LK_LKOP2) {
                buildWarnings.add("Component '" + coupler.getName()
                        + "' (mutual inductance) could not be resolved to two coupled inductors and is ignored");
                continue;
            }
            double l1 = netlist.getParameter(idx1)[InductorParameters.INDEX_INDUCTANCE];
            double l2 = netlist.getParameter(idx2)[InductorParameters.INDEX_INDUCTANCE];
            if (l1 <= 0 || l2 <= 0) {
                buildWarnings.add("Component '" + coupler.getName()
                        + "' (mutual inductance) references inductors with invalid inductance and is ignored");
                continue;
            }
            netlist.registerMutualCoupling(idx1, idx2, k, l1, l2);
        }
    }

    /** Classic label tokens may carry a leading '/' ("/Lc.1") — drop it. */
    private static String stripLabelPrefix(String label) {
        if (label == null) {
            return "";
        }
        String trimmed = label.trim();
        return trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
    }

    /**
     * Extracts circuit topology by tracing schematic wires to component terminals.
     */
    private static CircuitNetlist buildFromWiresAndComponents(
            List<CircuitModel.ComponentData> components,
            List<CircuitModel.ConnectionData> connections,
            List<WindingPair> windingPairs,
            List<CircuitModel.ComponentData> mutualCouplers) {

        WireNets wireNets = buildWireNets(connections);
        DisjointSet<String> pointDs = new DisjointSet<>();
        Map<String, String> labelToKey = new HashMap<>();
        Set<String> groundPoints = new HashSet<>();

        // 1. Wire labels name the whole wire net
        for (CircuitModel.ConnectionData conn : connections) {
            int[][] pts = conn.getPoints();
            if (pts == null || pts.length == 0) continue;

            if (isValidLabel(conn.getLabel())) {
                String lbl = conn.getLabel().trim();
                String key = wireNets.netKey(new GridPoint(pts[0][0], pts[0][1]));
                pointDs.find(key);
                if (isGroundLabel(lbl)) {
                    groundPoints.add(key);
                } else if (labelToKey.containsKey(lbl)) {
                    pointDs.union(key, labelToKey.get(lbl));
                } else {
                    labelToKey.put(lbl, key);
                }
            }
        }

        // 2. Map component terminals to points
        // Count how many terminals reside at each GridPoint to detect coincident (pin-to-pin) terminals
        Map<GridPoint, Integer> terminalUsageCount = new HashMap<>();
        for (CircuitModel.ComponentData comp : components) {
            GridPoint[] terms = computeComponentTerminalsAny(comp);
            int termCount = isGlobalTerminal(comp.getType()) ? 1 : terms.length;
            for (int t = 0; t < termCount; t++) {
                terminalUsageCount.put(terms[t], terminalUsageCount.getOrDefault(terms[t], 0) + 1);
            }
        }

        List<String> buildWarnings = new ArrayList<>();
        List<CircuitModel.ComponentData> branchComponents = new ArrayList<>();
        for (CircuitModel.ComponentData comp : components) {
            int typ = comp.getType();
            GridPoint[] terms = computeComponentTerminalsAny(comp);
            int termCount = isGlobalTerminal(typ) ? 1 : terms.length;

            // Register labels / grounds
            for (int t = 0; t < termCount; t++) {
                String key = wireNets.netKey(terms[t]);
                pointDs.find(key);

                boolean touchesWire = wireNets.touchesWire(terms[t]);
                boolean isCoincident = terminalUsageCount.getOrDefault(terms[t], 0) > 1;
                boolean hasOpticalConnection = touchesWire || isCoincident;

                String[] pinLabels;
                if (typ == CircuitTypCore.LK_OPV1.getTypeNumber()) {
                    String[] xl = comp.getTerminalXLabels();
                    String[] yl = comp.getTerminalYLabels();
                    if (t == 0) pinLabels = xl.length > 0 ? new String[]{xl[0]} : new String[0];
                    else if (t == 1) pinLabels = xl.length > 1 ? new String[]{xl[1]} : new String[0];
                    else pinLabels = yl.length > 0 ? new String[]{yl[0]} : new String[0];
                } else if (typ == CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber()
                        || typ == CircuitTypCore.LK_MOTOR_IMA.getTypeNumber()
                        || typ == CircuitTypCore.LK_MOTOR_IMC.getTypeNumber()
                        || typ == CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber()) {
                    String[] xl = comp.getTerminalXLabels();
                    String[] yl = comp.getTerminalYLabels();
                    if (t < 3) pinLabels = xl.length > t ? new String[]{xl[t]} : new String[0];
                    else pinLabels = yl.length > 0 ? new String[]{yl[0]} : new String[0];
                } else if (typ == CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber()
                        || typ == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()) {
                    String[] xl = comp.getTerminalXLabels();
                    String[] yl = comp.getTerminalYLabels();
                    if (t < 3) pinLabels = xl.length > t ? new String[]{xl[t]} : new String[0];
                    else if (t == 3) pinLabels = yl.length > 0 ? new String[]{yl[0]} : new String[0];
                    else if (t == 4) pinLabels = yl.length > 1 ? new String[]{yl[1]} : new String[0];
                    else pinLabels = yl.length > 2 ? new String[]{yl[2]} : new String[0];
                } else if (typ == CircuitTypCore.LK_MOTOR.getTypeNumber()
                        && gecko.core.machine.DcMachineParameters.isFourPinSeparate(comp)) {
                    String[] xl = comp.getTerminalXLabels();
                    String[] yl = comp.getTerminalYLabels();
                    if (t < 2) pinLabels = xl.length > t ? new String[]{xl[t]} : new String[0];
                    else pinLabels = yl.length > (t - 2) ? new String[]{yl[t - 2]} : new String[0];
                } else if (typ == CircuitTypCore.LK_INV_AVG.getTypeNumber()) {
                    String[] xl = comp.getTerminalXLabels();
                    String[] yl = comp.getTerminalYLabels();
                    if (t < 2) pinLabels = xl.length > t ? new String[]{xl[t]} : new String[0];
                    else pinLabels = yl.length > (t - 2) ? new String[]{yl[t - 2]} : new String[0];
                } else {
                    pinLabels = t == 0 ? comp.getTerminalXLabels() : comp.getTerminalYLabels();
                }

                // If terminal has no optical connection (floating in empty space), it must NOT be connected
                // to any net by label! It remains an isolated open-circuit node.
                if (hasOpticalConnection) {
                    for (String l : pinLabels) {
                        if (isValidLabel(l)) {
                            String lbl = l.trim();
                            if (isGroundLabel(lbl)) {
                                groundPoints.add(key);
                            } else if (labelToKey.containsKey(lbl)) {
                                String otherKey = labelToKey.get(lbl);
                                if (!wouldShortCircuitBranchInDisjointSet(key, otherKey, pointDs, branchComponents, wireNets)) {
                                    pointDs.union(key, otherKey);
                                } else {
                                    buildWarnings.add("DRC_LABEL_COLLISION: Net label '" + lbl
                                            + "' on component '" + comp.getName()
                                            + "' would short-circuit a branch component across its terminals; union rejected.");
                                }
                            } else {
                                labelToKey.put(lbl, key);
                            }
                        }
                    }
                } else {
                    for (String l : pinLabels) {
                        if (isValidLabel(l)) {
                            String lbl = l.trim();
                            if (labelToKey.containsKey(lbl) || isGroundLabel(lbl)) {
                                buildWarnings.add("DRC_LABEL_COLLISION: Unattached terminal of component '"
                                        + comp.getName() + "' carries net label '" + lbl
                                        + "' which collides with a physically connected net; label ignored.");
                            }
                        }
                    }
                }
            }

            if (isGlobalTerminal(typ)) {
                groundPoints.add(wireNets.netKey(terms[0]));
            }

            // Only electrical/thermal branches are added to MNA netlist elements;
            // BJTs are collected for the hidden-subcircuit expansion below.
            // Mutual couplers (type 9) are registered separately by
            // registerMutualCouplers, which emits its own precise warnings
            // when a coupler fails to resolve.
            if (!isNonBranchComponent(typ)
                    && typ != CircuitTypCore.LK_BJT.getTypeNumber()
                    && typ != CircuitTypCore.TH_MODUL.getTypeNumber()
                    && typ != CircuitTypCore.LK_OPV1.getTypeNumber()
                    && typ != CircuitTypCore.LK_LISN.getTypeNumber()
                    && typ != CircuitTypCore.LK_MOTOR.getTypeNumber()
                    && typ != CircuitTypCore.LK_MOTOR_PERM.getTypeNumber()
                    && typ != CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber()
                    && typ != CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber()
                    && typ != CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()
                    && typ != CircuitTypCore.LK_MOTOR_IMA.getTypeNumber()
                    && typ != CircuitTypCore.LK_MOTOR_IMC.getTypeNumber()
                    && typ != CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber()
                    && typ != CircuitTypCore.LK_INV_AVG.getTypeNumber()) {
                branchComponents.add(comp);
            }
        }

        List<CircuitModel.ComponentData> thermalModules = new ArrayList<>();
        List<CircuitModel.ComponentData> opAmps = new ArrayList<>();
        List<CircuitModel.ComponentData> lisns = new ArrayList<>();
        List<CircuitModel.ComponentData> pmsms = new ArrayList<>();
        List<CircuitModel.ComponentData> woundSms = new ArrayList<>();
        List<CircuitModel.ComponentData> inductionMotors = new ArrayList<>();
        List<CircuitModel.ComponentData> dcMotors = new ArrayList<>();
        List<CircuitModel.ComponentData> avgInvs = new ArrayList<>();
        for (CircuitModel.ComponentData comp : components) {
            if (comp.getType() == CircuitTypCore.TH_MODUL.getTypeNumber()) {
                thermalModules.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_OPV1.getTypeNumber()) {
                opAmps.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_LISN.getTypeNumber()) {
                lisns.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber()) {
                pmsms.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()) {
                woundSms.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_MOTOR_IMA.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_IMC.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber()) {
                inductionMotors.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_MOTOR.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_PERM.getTypeNumber()) {
                dcMotors.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_INV_AVG.getTypeNumber()) {
                avgInvs.add(comp);
            }
        }

        List<CircuitModel.ComponentData> bjts = new ArrayList<>();
        for (CircuitModel.ComponentData comp : components) {
            if (comp.getType() == CircuitTypCore.LK_BJT.getTypeNumber()) {
                bjts.add(comp);
            }
        }

        int elementCount = branchComponents.size();
        GridPoint[][] compTerminals = new GridPoint[elementCount][2];
        for (int i = 0; i < elementCount; i++) {
            compTerminals[i] = computeComponentTerminals(branchComponents.get(i));
        }

        // 3. Assign node indices
        // Ground is node 0
        Map<String, Integer> rootToNode = new HashMap<>();
        for (String gk : groundPoints) {
            rootToNode.put(pointDs.find(gk), 0);
        }

        int nextNode = 1;
        for (int i = 0; i < elementCount; i++) {
            for (int t = 0; t < 2; t++) {
                String root = pointDs.find(wireNets.netKey(compTerminals[i][t]));
                if (!rootToNode.containsKey(root)) {
                    rootToNode.put(root, nextNode++);
                }
            }
        }

        // If no explicit ground was specified, map the root of the first negative terminal to node 0
        if (groundPoints.isEmpty() && elementCount > 0) {
            String defaultGroundRoot = pointDs.find(wireNets.netKey(compTerminals[0][1]));
            int oldNode = rootToNode.getOrDefault(defaultGroundRoot, 1);
            if (oldNode != 0) {
                rootToNode.put(defaultGroundRoot, 0);
            }
        }

        int maxNodeIndex = 0;
        for (int idx : rootToNode.values()) {
            if (idx > maxNodeIndex) maxNodeIndex = idx;
        }

        // 4. Build component type, source number, node arrays, and parameter arrays
        int voltageSourceCount = 0;
        int[] voltageSourceNumbers = new int[elementCount];
        CircuitTypCore[] types = new CircuitTypCore[elementCount];

        for (int i = 0; i < elementCount; i++) {
            CircuitModel.ComponentData comp = branchComponents.get(i);
            CircuitTypCore typ = CircuitTypCore.findByTypeNumber(comp.getType());
            if (typ == null) {
                typ = CircuitTypCore.LK_R;
                buildWarnings.add("Component '" + comp.getName() + "' has unknown type "
                        + comp.getType() + " and is simulated as a resistor");
            }
            types[i] = typ;

            if (typ.requiresVoltageSourceHandling()) {
                voltageSourceNumbers[i] = ++voltageSourceCount;
            } else {
                voltageSourceNumbers[i] = -1;
            }
        }

        int[] nodeX = new int[elementCount];
        int[] nodeY = new int[elementCount];
        double[][] params = new double[elementCount][40];

        for (int i = 0; i < elementCount; i++) {
            CircuitModel.ComponentData comp = branchComponents.get(i);
            if (types[i] == CircuitTypCore.TH_PvCHIP
                    && !wireNets.touchesWire(compTerminals[i][0])
                    && terminalUsageCount.getOrDefault(compTerminals[i][0], 0) <= 1) {
                nodeX[i] = 0;
            } else {
                nodeX[i] = rootToNode.getOrDefault(pointDs.find(wireNets.netKey(compTerminals[i][0])), 0);
            }
            if (types[i] == CircuitTypCore.TH_AMBIENT) {
                nodeY[i] = 0;
            } else if (types[i] == CircuitTypCore.TH_PvCHIP
                    && !wireNets.touchesWire(compTerminals[i][1])
                    && terminalUsageCount.getOrDefault(compTerminals[i][1], 0) <= 1) {
                nodeY[i] = nodeX[i];
            } else {
                nodeY[i] = rootToNode.getOrDefault(pointDs.find(wireNets.netKey(compTerminals[i][1])), 0);
            }
            params[i] = extractComponentParameters(comp);
        }
        // Guard against degenerate grounded TH_AMBIENT (0 - 0 = 0 singular row)
        voltageSourceCount = guardDegenerateThermalAmbient(types, nodeX, nodeY, voltageSourceNumbers);

        // ===== BJT hidden-subcircuit expansion =====
        // Port of the classic BJT model: five two-terminal elements around an
        // internal mid node — base resistor, collector/emitter junction
        // diodes, and beta-scaled current sources driven by the base-resistor
        // voltage. NPN pulls current from C and E into mid; PNP mirrors all
        // three element directions.
        List<int[]> vccsPairs = new ArrayList<>();
        List<Double> vccsGains = new ArrayList<>();
        List<Long> bjtUids = new ArrayList<>();
        List<String> bjtNames = new ArrayList<>();
        // components already includes any expanded transformer windings, so
        // this base sits above every real AND synthetic uid in play; the
        // running counter keeps subcircuit uids unique across multiple BJTs.
        long syntheticUid = nextSyntheticUid(components);
        if (!bjts.isEmpty()) {
            int extra = bjts.size() * BjtParameters.SUBCIRCUIT_ELEMENT_COUNT;
            types = Arrays.copyOf(types, elementCount + extra);
            nodeX = Arrays.copyOf(nodeX, elementCount + extra);
            nodeY = Arrays.copyOf(nodeY, elementCount + extra);
            voltageSourceNumbers = Arrays.copyOf(voltageSourceNumbers, elementCount + extra);
            double[][] grownParams = new double[elementCount + extra][];
            System.arraycopy(params, 0, grownParams, 0, elementCount);
            params = grownParams;

            double rOn = BjtParameters.JUNCTION_R_ON;
            double uF = BjtParameters.JUNCTION_U_FORWARD;
            double rOff = BjtParameters.JUNCTION_R_OFF;

            for (CircuitModel.ComponentData bjt : bjts) {
                double betaF = positiveParameter(bjt, BjtParameters.INDEX_BETA_F, BjtParameters.DEFAULT_BETA_F);
                double betaB = positiveParameter(bjt, BjtParameters.INDEX_BETA_B, BjtParameters.DEFAULT_BETA_B);
                double rBase = positiveParameter(bjt, BjtParameters.INDEX_R_BASE, BjtParameters.DEFAULT_R_BASE);
                boolean npn = positiveParameter(bjt, BjtParameters.INDEX_POLARITY, 1.0) >= 0;

                GridPoint[] pins = computeComponentTerminalsAny(bjt); // C, B, E
                int[] pinNodes = new int[3];
                for (int t = 0; t < 3; t++) {
                    String root = pointDs.find(wireNets.netKey(pins[t]));
                    Integer existing = rootToNode.get(root);
                    if (existing != null) {
                        pinNodes[t] = existing;
                    } else {
                        // unwired pin: isolated node, pinned by the island logic
                        pinNodes[t] = nextNode;
                        rootToNode.put(root, nextNode);
                        nextNode++;
                    }
                }
                int cNode = pinNodes[0];
                int bNode = pinNodes[1];
                int eNode = pinNodes[2];
                int mid = nextNode++;
                maxNodeIndex = mid;

                int rbIdx = elementCount++;
                types[rbIdx] = CircuitTypCore.LK_R;
                nodeX[rbIdx] = bNode;
                nodeY[rbIdx] = mid;
                voltageSourceNumbers[rbIdx] = -1;
                params[rbIdx] = new double[40];
                params[rbIdx][ResistorParameters.INDEX_RESISTANCE] = rBase;

                int dcIdx = elementCount++;
                types[dcIdx] = CircuitTypCore.LK_D;
                nodeX[dcIdx] = npn ? mid : cNode;
                nodeY[dcIdx] = npn ? cNode : mid;
                voltageSourceNumbers[dcIdx] = -1;
                params[dcIdx] = new double[]{rOn, uF, rOn, rOff};

                int deIdx = elementCount++;
                types[deIdx] = CircuitTypCore.LK_D;
                nodeX[deIdx] = npn ? mid : eNode;
                nodeY[deIdx] = npn ? eNode : mid;
                voltageSourceNumbers[deIdx] = -1;
                params[deIdx] = new double[]{rOn, uF, rOn, rOff};

                int fcIdx = elementCount++;
                types[fcIdx] = CircuitTypCore.LK_I;
                nodeX[fcIdx] = npn ? cNode : mid;
                nodeY[fcIdx] = npn ? mid : cNode;
                voltageSourceNumbers[fcIdx] = -1;
                params[fcIdx] = new double[40];
                params[fcIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY;

                int feIdx = elementCount++;
                types[feIdx] = CircuitTypCore.LK_I;
                nodeX[feIdx] = npn ? eNode : mid;
                nodeY[feIdx] = npn ? mid : eNode;
                voltageSourceNumbers[feIdx] = -1;
                params[feIdx] = new double[40];
                params[feIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY;

                vccsPairs.add(new int[]{fcIdx, rbIdx});
                vccsPairs.add(new int[]{feIdx, rbIdx});
                vccsGains.add(betaF / rBase);
                vccsGains.add(betaB / rBase);
                long origUid = bjt.getUniqueObjectIdentifier();
                String bjtName = bjt.getName() != null ? bjt.getName() : "BJT";
                bjtUids.add(syntheticUid++);
                bjtNames.add(bjtName + " rb");
                bjtUids.add(syntheticUid++);
                bjtNames.add(bjtName + " dc");
                bjtUids.add(syntheticUid++);
                bjtNames.add(bjtName + " de");
                bjtUids.add(origUid != 0 ? origUid : syntheticUid++);
                bjtNames.add(bjtName);
                bjtUids.add(syntheticUid++);
                bjtNames.add(bjtName + " fe");
            }
        }

        // ===== TH_MODUL, LK_OPV1, LK_LISN, and LK_MOTOR_PMSM subcircuit expansions =====
        List<int[]> opVcvsPairs = new ArrayList<>();
        List<Double> opVcvsGains = new ArrayList<>();
        Map<String, Integer> extraSignalLabels = new LinkedHashMap<>();
        List<CircuitNetlist.MachineBinding> machineBindings = new ArrayList<>();
        List<CircuitNetlist.AvgInverterBinding> avgInverterBindings = new ArrayList<>();
        if (!thermalModules.isEmpty() || !opAmps.isEmpty() || !lisns.isEmpty()
                || !pmsms.isEmpty() || !woundSms.isEmpty() || !inductionMotors.isEmpty()
                || !dcMotors.isEmpty() || !avgInvs.isEmpty()) {
            int[] nextNodeRef = new int[]{Math.max(nextNode, maxNodeIndex + 1)};
            SubcircuitExpansionState st = new SubcircuitExpansionState(
                    types, nodeX, nodeY, voltageSourceNumbers, params,
                    elementCount, maxNodeIndex, voltageSourceCount, syntheticUid,
                    bjtUids, bjtNames);
            for (CircuitModel.ComponentData mod : thermalModules) {
                GridPoint[] terms = computeComponentTerminals(mod);
                int chipNode = resolveOrAllocateWireNode(terms[0], wireNets, pointDs, rootToNode, nextNodeRef);
                int sinkNode = resolveOrAllocateWireNode(terms[1], wireNets, pointDs, rootToNode, nextNodeRef);
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                appendThermalModuleSubcircuit(st, mod, chipNode, sinkNode);
            }
            for (CircuitModel.ComponentData op : opAmps) {
                GridPoint[] terms = computeComponentTerminalsAny(op);
                int nPlus = resolveOrAllocateWireNode(terms[0], wireNets, pointDs, rootToNode, nextNodeRef);
                int nMinus = resolveOrAllocateWireNode(terms[1], wireNets, pointDs, rootToNode, nextNodeRef);
                int nOut = resolveOrAllocateWireNode(terms[2], wireNets, pointDs, rootToNode, nextNodeRef);
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                appendOpAmpSubcircuit(st, op, nPlus, nMinus, nOut, 0, opVcvsPairs, opVcvsGains);
            }
            for (CircuitModel.ComponentData lisn : lisns) {
                GridPoint[] terms = computeComponentTerminals(lisn);
                int lineNode = resolveOrAllocateWireNode(terms[0], wireNets, pointDs, rootToNode, nextNodeRef);
                int eutNode = resolveOrAllocateWireNode(terms[1], wireNets, pointDs, rootToNode, nextNodeRef);
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                appendLisnSubcircuit(st, lisn, lineNode, eutNode, extraSignalLabels);
            }
            for (CircuitModel.ComponentData motor : pmsms) {
                GridPoint[] terms = computeComponentTerminalsAny(motor);
                int nU = resolveOrAllocateWireNode(terms[0], wireNets, pointDs, rootToNode, nextNodeRef);
                int nV = resolveOrAllocateWireNode(terms[1], wireNets, pointDs, rootToNode, nextNodeRef);
                int nW = resolveOrAllocateWireNode(terms[2], wireNets, pointDs, rootToNode, nextNodeRef);
                int nN = terms.length > 3
                        ? resolveOrAllocateWireNode(terms[3], wireNets, pointDs, rootToNode, nextNodeRef)
                        : -1;
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                machineBindings.add(appendPmsmSubcircuit(st, motor, nU, nV, nW, nN));
            }
            for (CircuitModel.ComponentData motor : woundSms) {
                GridPoint[] terms = computeComponentTerminalsAny(motor);
                int nU = resolveOrAllocateWireNode(terms[0], wireNets, pointDs, rootToNode, nextNodeRef);
                int nV = resolveOrAllocateWireNode(terms[1], wireNets, pointDs, rootToNode, nextNodeRef);
                int nW = resolveOrAllocateWireNode(terms[2], wireNets, pointDs, rootToNode, nextNodeRef);
                int nFp = resolveOrAllocateWireNode(terms[3], wireNets, pointDs, rootToNode, nextNodeRef);
                int nFm = resolveOrAllocateWireNode(terms[4], wireNets, pointDs, rootToNode, nextNodeRef);
                int nN = terms.length > 5
                        ? resolveOrAllocateWireNode(terms[5], wireNets, pointDs, rootToNode, nextNodeRef)
                        : -1;
                final boolean roundRotor = motor.getType() == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber();
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                machineBindings.add(appendWoundRotorSmSubcircuit(st, motor, nU, nV, nW, nFp, nFm, nN, roundRotor));
            }
            for (CircuitModel.ComponentData motor : inductionMotors) {
                GridPoint[] terms = computeComponentTerminalsAny(motor);
                int nU = resolveOrAllocateWireNode(terms[0], wireNets, pointDs, rootToNode, nextNodeRef);
                int nV = resolveOrAllocateWireNode(terms[1], wireNets, pointDs, rootToNode, nextNodeRef);
                int nW = resolveOrAllocateWireNode(terms[2], wireNets, pointDs, rootToNode, nextNodeRef);
                int nN = terms.length > 3
                        ? resolveOrAllocateWireNode(terms[3], wireNets, pointDs, rootToNode, nextNodeRef)
                        : -1;
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                machineBindings.add(appendInductionMotorSubcircuit(st, motor, nU, nV, nW, nN));
            }
            for (CircuitModel.ComponentData motor : dcMotors) {
                GridPoint[] terms = computeComponentTerminalsAny(motor);
                int nA1 = resolveOrAllocateWireNode(terms[0], wireNets, pointDs, rootToNode, nextNodeRef);
                int nA2 = resolveOrAllocateWireNode(terms[1], wireNets, pointDs, rootToNode, nextNodeRef);
                int nFp = terms.length > 2
                        ? resolveOrAllocateWireNode(terms[2], wireNets, pointDs, rootToNode, nextNodeRef)
                        : -1;
                int nFm = terms.length > 3
                        ? resolveOrAllocateWireNode(terms[3], wireNets, pointDs, rootToNode, nextNodeRef)
                        : -1;
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                machineBindings.add(appendDcMotorSubcircuit(st, motor, nA1, nA2, nFp, nFm));
            }
            for (CircuitModel.ComponentData inv : avgInvs) {
                GridPoint[] terms = computeComponentTerminalsAny(inv);
                int nDcP = resolveOrAllocateWireNode(terms[0], wireNets, pointDs, rootToNode, nextNodeRef);
                int nDcM = resolveOrAllocateWireNode(terms[1], wireNets, pointDs, rootToNode, nextNodeRef);
                int nU = resolveOrAllocateWireNode(terms[2], wireNets, pointDs, rootToNode, nextNodeRef);
                int nV = resolveOrAllocateWireNode(terms[3], wireNets, pointDs, rootToNode, nextNodeRef);
                int nW = resolveOrAllocateWireNode(terms[4], wireNets, pointDs, rootToNode, nextNodeRef);
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                avgInverterBindings.add(appendAvgInverterSubcircuit(st, inv, nDcP, nDcM, nU, nV, nW));
            }
            types = st.types;
            nodeX = st.nodeX;
            nodeY = st.nodeY;
            voltageSourceNumbers = st.voltageSourceNumbers;
            params = st.params;
            elementCount = st.elementCount;
            maxNodeIndex = st.maxNodeIndex;
            voltageSourceCount = st.voltageSourceCount;
        }

        boolean hasExplicitGround = !groundPoints.isEmpty();
        CircuitNetlist netlist = finishNetlist(types, nodeX, nodeY, voltageSourceNumbers, params,
                maxNodeIndex, voltageSourceCount, elementCount, buildWarnings,
                branchComponents, branchComponents.size(),
                bjtUids.stream().mapToLong(Long::longValue).toArray(),
                bjtNames.toArray(new String[0]),
                vccsPairs, vccsGains, windingPairs, mutualCouplers, hasExplicitGround);

        for (int i = 0; i < opVcvsPairs.size(); i++) {
            netlist.registerVcvs(opVcvsPairs.get(i)[0], opVcvsPairs.get(i)[1], opVcvsGains.get(i));
        }
        for (CircuitNetlist.MachineBinding mb : machineBindings) {
            netlist.registerMachineBinding(mb);
        }
        for (CircuitNetlist.AvgInverterBinding ib : avgInverterBindings) {
            netlist.registerAvgInverterBinding(ib);
        }
        for (Map.Entry<String, Integer> entry : extraSignalLabels.entrySet()) {
            netlist.getLabelResolver().addLabel(entry.getKey(), entry.getValue());
        }

        // expose net labels so simulations can resolve signals like "V_out"
        for (Map.Entry<String, String> entry : labelToKey.entrySet()) {
            Integer node = rootToNode.get(pointDs.find(entry.getValue()));
            if (node != null) {
                netlist.getLabelResolver().addLabel(entry.getKey(), node);
            }
        }
        if (!groundPoints.isEmpty()) {
            netlist.getLabelResolver().addLabel("GND", 0);
        }
        return netlist;
    }

    /**
     * Input and output terminal of a two-port component at {@code ±TERMINAL_DISTANCE}
     * grid units along the flow direction; orientation 0 falls back to NORTH_SOUTH.
     */
    private static GridPoint[] computeComponentTerminals(CircuitModel.ComponentData comp) {
        int x = comp.getPosition() != null && comp.getPosition().length >= 2 ? comp.getPosition()[0] : 0;
        int y = comp.getPosition() != null && comp.getPosition().length >= 2 ? comp.getPosition()[1] : 0;
        int orient = comp.getOrientation() != 0 ? comp.getOrientation() : ComponentTerminals.NORTH_SOUTH;

        int[] dir = ComponentTerminals.flowVector(orient);
        GridPoint input = new GridPoint(
                x - dir[0] * ComponentTerminals.TERMINAL_DISTANCE,
                y - dir[1] * ComponentTerminals.TERMINAL_DISTANCE);
        GridPoint output = new GridPoint(
                x + dir[0] * ComponentTerminals.TERMINAL_DISTANCE,
                y + dir[1] * ComponentTerminals.TERMINAL_DISTANCE);
        return new GridPoint[]{input, output};
    }

    /**
     * Classic wire connectivity model. Each wire forms one conductor; two
     * wires merge only when one wire's path contains the other's ENDPOINT
     * (T-junction or corner junction). Wires that merely cross at a point
     * that is mid-path for both stay separate — the classic {@code Connection}
     * exposes only its two endpoint terminals to
     * {@code PotentialArea.geometricOnSamePotential}, so a shared mid-path
     * point alone connects nothing. Terminals attach to a wire when they lie
     * anywhere on its path.
     */
    private static final class WireNets {
        private final Map<GridPoint, Integer> pointToWireId = new HashMap<>();
        private final DisjointSet<Integer> wireIds = new DisjointSet<>();

        /** Stable identity of the net a schematic point belongs to. */
        String netKey(GridPoint p) {
            Integer wireId = pointToWireId.get(p);
            return wireId != null ? "W" + wireIds.find(wireId) : "P" + p.x + "," + p.y;
        }

        boolean touchesWire(GridPoint p) {
            return pointToWireId.containsKey(p);
        }
    }

    private static boolean hasSchematicWires(List<CircuitModel.ConnectionData> connections) {
        if (connections == null) return false;
        for (CircuitModel.ConnectionData conn : connections) {
            if (conn.getPoints() != null && conn.getPoints().length > 0) {
                String type = conn.getType();
                if (type == null || "LK".equalsIgnoreCase(type)
                        || "THERMAL".equalsIgnoreCase(type) || "THERM".equalsIgnoreCase(type)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasNonStandardPinComponents(List<CircuitModel.ComponentData> components) {
        if (components == null) return false;
        for (CircuitModel.ComponentData comp : components) {
            // LK_OPV1, LK_MOTOR_PMSM, and LK_INV_AVG use multi-pin schematic geometry
            if (comp.getType() == CircuitTypCore.LK_OPV1.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_IMA.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_IMC.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber()
                    || (comp.getType() == CircuitTypCore.LK_MOTOR.getTypeNumber()
                        && gecko.core.machine.DcMachineParameters.isFourPinSeparate(comp))
                    || comp.getType() == CircuitTypCore.LK_INV_AVG.getTypeNumber()) {
                return true;
            }
        }
        return false;
    }

    private static List<GridPoint> toPointPath(int[][] points) {
        List<GridPoint> path = new ArrayList<>();
        if (points == null) {
            return path;
        }
        for (int[] p : points) {
            if (p != null && p.length >= 2) {
                path.add(new GridPoint(p[0], p[1]));
            }
        }
        return path;
    }

    private static WireNets buildWireNets(List<CircuitModel.ConnectionData> connections) {
        WireNets nets = new WireNets();
        if (connections == null) {
            return nets;
        }
        List<List<GridPoint>> wires = new ArrayList<>();
        List<String> wireDomains = new ArrayList<>();
        for (CircuitModel.ConnectionData conn : connections) {
            if (conn.getPoints() == null) {
                continue;
            }
            String type = conn.getType();
            if (type != null && !"LK".equalsIgnoreCase(type)
                    && !"THERMAL".equalsIgnoreCase(type) && !"THERM".equalsIgnoreCase(type)) {
                continue;
            }
            String domain = type == null || "LK".equalsIgnoreCase(type) ? "LK" : "THERMAL";
            List<GridPoint> path = toPointPath(conn.getPoints());
            if (!path.isEmpty()) {
                wires.add(path);
                wireDomains.add(domain);
            }
        }
        DisjointSet<Integer> ids = nets.wireIds;
        Map<GridPoint, List<Integer>> wiresThroughPoint = new HashMap<>();
        for (int i = 0; i < wires.size(); i++) {
            ids.find(i);
            for (GridPoint gp : wires.get(i)) {
                wiresThroughPoint.computeIfAbsent(gp, k -> new ArrayList<>()).add(i);
                nets.pointToWireId.putIfAbsent(gp, i);
            }
        }
        for (int i = 0; i < wires.size(); i++) {
            List<GridPoint> path = wires.get(i);
            GridPoint[] ends = {path.get(0), path.get(path.size() - 1)};
            String domainI = wireDomains.get(i);
            for (GridPoint end : ends) {
                for (int j : wiresThroughPoint.getOrDefault(end, List.of())) {
                    if (domainI.equalsIgnoreCase(wireDomains.get(j))) {
                        ids.union(i, j);
                    }
                }
            }
        }
        return nets;
    }

    private static boolean isValidLabel(String label) {
        if (label == null) return false;
        String trimmed = label.trim();
        return !trimmed.isEmpty() && !trimmed.equalsIgnoreCase("NIX_NIX_NIX");
    }

    private static boolean isGroundLabel(String label) {
        if (label == null) return false;
        String trimmed = label.trim().toLowerCase();
        return trimmed.equals("0") || trimmed.equals("/0") || trimmed.equals("gnd") || trimmed.equals("ground");
    }

    /**
     * First synthetic uid for hidden expansion elements: one above every uid
     * in the given list (which may already contain earlier synthetic
     * elements), so references by uid can never mis-target.
     */
    private static long nextSyntheticUid(List<CircuitModel.ComponentData> components) {
        long max = 0;
        for (CircuitModel.ComponentData comp : components) {
            max = Math.max(max, comp.getUniqueObjectIdentifier());
        }
        return max + 1;
    }

    private static boolean isNonBranchComponent(int typ) {
        CircuitTypCore type = CircuitTypCore.findByTypeNumber(typ);
        return type != null && !type.isBranchComponent();
    }

    private static boolean isGlobalTerminal(int typ) {
        return typ == CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber()
                || typ == CircuitTypCore.REL_GLOBAL_TERMINAL.getTypeNumber()
                || typ == CircuitTypCore.TH_GLOBAL_TERMINAL.getTypeNumber();
    }

    private static int resolveOrAllocateWireNode(
            GridPoint pt, WireNets wireNets, DisjointSet<String> pointDs,
            Map<String, Integer> rootToNode, int[] nextNodeRef) {
        String root = pointDs.find(wireNets.netKey(pt));
        Integer existing = rootToNode.get(root);
        if (existing != null) {
            return existing;
        }
        int allocated = nextNodeRef[0]++;
        rootToNode.put(root, allocated);
        return allocated;
    }

    private static int resolvePinNode(
            GridPoint pt, String label, WireNets wireNets,
            Map<String, Integer> rootToNode, Map<String, Integer> labelToNode,
            int[] nextNodeRef) {
        if (wireNets.touchesWire(pt)) {
            String key = wireNets.netKey(pt);
            Integer existing = rootToNode.get(key);
            if (existing != null) {
                return existing;
            }
            if (label != null && isValidLabel(label)) {
                int node = isGroundLabel(label) ? 0 : labelToNode.getOrDefault(label, nextNodeRef[0]++);
                rootToNode.put(key, node);
                return node;
            }
            int allocated = nextNodeRef[0]++;
            rootToNode.put(key, allocated);
            return allocated;
        }
        if (label != null && isValidLabel(label)) {
            return isGroundLabel(label) ? 0 : labelToNode.getOrDefault(label, 0);
        }
        String key = wireNets.netKey(pt);
        Integer existing = rootToNode.get(key);
        if (existing != null) {
            return existing;
        }
        int allocated = nextNodeRef[0]++;
        rootToNode.put(key, allocated);
        return allocated;
    }

    private static final class SubcircuitExpansionState {
        CircuitTypCore[] types;
        int[] nodeX;
        int[] nodeY;
        int[] voltageSourceNumbers;
        double[][] params;
        int elementCount;
        int maxNodeIndex;
        int voltageSourceCount;
        long syntheticUid;
        final List<Long> extraUids;
        final List<String> extraNames;

        SubcircuitExpansionState(CircuitTypCore[] types, int[] nodeX, int[] nodeY,
                                 int[] voltageSourceNumbers, double[][] params,
                                 int elementCount, int maxNodeIndex, int voltageSourceCount,
                                 long syntheticUid, List<Long> extraUids, List<String> extraNames) {
            this.types = types;
            this.nodeX = nodeX;
            this.nodeY = nodeY;
            this.voltageSourceNumbers = voltageSourceNumbers;
            this.params = params;
            this.elementCount = elementCount;
            this.maxNodeIndex = maxNodeIndex;
            this.voltageSourceCount = voltageSourceCount;
            this.syntheticUid = syntheticUid;
            this.extraUids = extraUids;
            this.extraNames = extraNames;
        }

        void ensureCapacity(int additional) {
            int needed = elementCount + additional;
            if (needed > types.length) {
                types = Arrays.copyOf(types, needed);
                nodeX = Arrays.copyOf(nodeX, needed);
                nodeY = Arrays.copyOf(nodeY, needed);
                voltageSourceNumbers = Arrays.copyOf(voltageSourceNumbers, needed);
                params = Arrays.copyOf(params, needed);
            }
        }
    }

    /**
     * Expands one {@code TH_MODUL} (type 42) into a Cauer RC thermal stage
     * ({@code Rth} chip-to-heatsink, {@code Cth} chip-to-thermal-ground).
     */
    private static void appendThermalModuleSubcircuit(
            SubcircuitExpansionState st, CircuitModel.ComponentData mod,
            int chipNode, int sinkNode) {
        st.ensureCapacity(2);
        double[] mp = extractComponentParameters(mod);
        double rth = (mp.length > 0 && Double.isFinite(mp[0]) && mp[0] > 0.0) ? mp[0] : 1.0;
        double cth = (mp.length > 1 && Double.isFinite(mp[1]) && mp[1] > 0.0) ? mp[1] : 1.0;
        double t0 = (mp.length > 2 && Double.isFinite(mp[2])) ? mp[2] : 25.0;

        int rIdx = st.elementCount++;
        st.types[rIdx] = CircuitTypCore.TH_RTH;
        st.nodeX[rIdx] = chipNode;
        st.nodeY[rIdx] = sinkNode;
        st.voltageSourceNumbers[rIdx] = -1;
        st.params[rIdx] = new double[]{rth};

        int cIdx = st.elementCount++;
        st.types[cIdx] = CircuitTypCore.TH_CTH;
        st.nodeX[cIdx] = chipNode;
        st.nodeY[cIdx] = 0;
        st.voltageSourceNumbers[cIdx] = -1;
        st.params[cIdx] = new double[]{cth, t0};

        long origUid = mod.getUniqueObjectIdentifier();
        String modName = mod.getName() != null ? mod.getName() : "MOD";
        st.extraUids.add(origUid != 0 ? origUid : st.syntheticUid++);
        st.extraNames.add(modName);
        st.extraUids.add(st.syntheticUid++);
        st.extraNames.add(modName + " Cth");
    }

    /**
     * Expands one classic {@code LK_OPV1} (type 22) into its differential input
     * resistor, optional linear single-pole RC filter (with post-pole capacitor
     * anti-windup applied in {@code HeadlessSimulationEngine} while railed),
     * rail-clamped VCVS output stage with optional slew-rate limiting
     * ({@code param6}), and output series resistor.
     */
    private static void appendOpAmpSubcircuit(
            SubcircuitExpansionState st, CircuitModel.ComponentData op,
            int nPlus, int nMinus, int nOut, int nRef,
            List<int[]> opVcvsPairs, List<Double> opVcvsGains) {
        double[] mp = extractComponentParameters(op);
        double rIn = (mp.length > 0 && Double.isFinite(mp[0]) && mp[0] >= 1.0) ? mp[0] : 90000.0;
        double rOut = (mp.length > 1 && Double.isFinite(mp[1]) && mp[1] >= 1e-4) ? mp[1] : 0.12;
        double fp = (mp.length > 4 && Double.isFinite(mp[4]) && mp[4] > 0.0) ? mp[4] : 0.0;
        double av = (mp.length > 5 && Double.isFinite(mp[5]) && mp[5] > 0.0) ? mp[5] : 10000.0;
        double uMax = (mp.length > 7 && Double.isFinite(mp[7])) ? mp[7] : 12.0;
        double uMin = (mp.length > 8 && Double.isFinite(mp[8])) ? mp[8] : -12.0;
        double slewRate = (mp.length > 6 && Double.isFinite(mp[6]) && mp[6] > 0.0) ? mp[6] : 0.0;
        if (uMax <= uMin) {
            uMax = 12.0;
            uMin = -12.0;
        }

        String opName = op.getName() != null ? op.getName() : "OP";
        long origUid = op.getUniqueObjectIdentifier();
        boolean hasPole = fp > 0.0;
        st.ensureCapacity(hasPole ? 6 : 3);

        // 1. Differential input resistance rIN between nPlus and nMinus
        int rInIdx = st.elementCount++;
        st.types[rInIdx] = CircuitTypCore.LK_R;
        st.nodeX[rInIdx] = nPlus;
        st.nodeY[rInIdx] = nMinus;
        st.voltageSourceNumbers[rInIdx] = -1;
        st.params[rInIdx] = new double[40];
        st.params[rInIdx][ResistorParameters.INDEX_RESISTANCE] = rIn;
        st.extraUids.add(st.syntheticUid++);
        st.extraNames.add(opName + " rIN");

        int senseIdx = rInIdx;
        double outGain = av;

        if (hasPole) {
            int nGain = ++st.maxNodeIndex;
            int nPole = ++st.maxNodeIndex;

            // Open-loop gain stage stays linear (no pre-pole voltage ceiling) so high-frequency
            // small-signal waveforms above fp are not prematurely slew-limited; anti-windup clamping
            // is applied post-pole to cPole in HeadlessSimulationEngine while output is railed.
            int eGainIdx = st.elementCount++;
            st.types[eGainIdx] = CircuitTypCore.LK_U;
            st.nodeX[eGainIdx] = nGain;
            st.nodeY[eGainIdx] = nRef;
            st.voltageSourceNumbers[eGainIdx] = ++st.voltageSourceCount;
            st.params[eGainIdx] = new double[40];
            st.params[eGainIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY;
            st.params[eGainIdx][SourceParameters.INDEX_CLAMP_STATE] = 0.0;
            st.params[eGainIdx][SourceParameters.INDEX_CLAMP_ENABLED] = 0.0;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(opName + " gain");
            opVcvsPairs.add(new int[]{eGainIdx, rInIdx});
            opVcvsGains.add(av);

            // Dominant-pole RC filter: f_p = 1 / (2*pi*R_p*C_p), R_p = 1 kOhm
            final double rPole = 1000.0;
            final double cPole = 1.0 / (2.0 * Math.PI * fp * rPole);
            int rPoleIdx = st.elementCount++;
            st.types[rPoleIdx] = CircuitTypCore.LK_R;
            st.nodeX[rPoleIdx] = nGain;
            st.nodeY[rPoleIdx] = nPole;
            st.voltageSourceNumbers[rPoleIdx] = -1;
            st.params[rPoleIdx] = new double[40];
            st.params[rPoleIdx][ResistorParameters.INDEX_RESISTANCE] = rPole;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(opName + " rPole");

            int cPoleIdx = st.elementCount++;
            st.types[cPoleIdx] = CircuitTypCore.LK_C;
            st.nodeX[cPoleIdx] = nPole;
            st.nodeY[cPoleIdx] = nRef;
            st.voltageSourceNumbers[cPoleIdx] = -1;
            st.params[cPoleIdx] = new double[40];
            st.params[cPoleIdx][0] = cPole;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(opName + " cPole");

            senseIdx = cPoleIdx;
            outGain = 1.0;
        }

        // Rail-clamped output voltage source (INDEX_CLAMP_ENABLED = 1.0 enables clamping in HeadlessSimulationEngine)
        int nIntOut = ++st.maxNodeIndex;
        int eOutIdx = st.elementCount++;
        st.types[eOutIdx] = CircuitTypCore.LK_U;
        st.nodeX[eOutIdx] = nIntOut;
        st.nodeY[eOutIdx] = nRef;
        st.voltageSourceNumbers[eOutIdx] = ++st.voltageSourceCount;
        st.params[eOutIdx] = new double[40];
        st.params[eOutIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY;
        st.params[eOutIdx][SourceParameters.INDEX_CLAMP_MIN] = uMin;
        st.params[eOutIdx][SourceParameters.INDEX_CLAMP_MAX] = uMax;
        st.params[eOutIdx][SourceParameters.INDEX_CLAMP_STATE] = 0.0;
        st.params[eOutIdx][SourceParameters.INDEX_CLAMP_ENABLED] = 1.0;
        st.params[eOutIdx][SourceParameters.INDEX_SLEW_RATE] = slewRate;
        st.params[eOutIdx][SourceParameters.INDEX_RAIL_MIN] = uMin;
        st.params[eOutIdx][SourceParameters.INDEX_RAIL_MAX] = uMax;
        st.extraUids.add(st.syntheticUid++);
        st.extraNames.add(opName + " outSrc");
        opVcvsPairs.add(new int[]{eOutIdx, senseIdx});
        opVcvsGains.add(outGain);

        // Output series resistance rOUT (carries original UID and name for probing)
        int rOutIdx = st.elementCount++;
        st.types[rOutIdx] = CircuitTypCore.LK_R;
        st.nodeX[rOutIdx] = nIntOut;
        st.nodeY[rOutIdx] = nOut;
        st.voltageSourceNumbers[rOutIdx] = -1;
        st.params[rOutIdx] = new double[40];
        st.params[rOutIdx][ResistorParameters.INDEX_RESISTANCE] = rOut;
        st.extraUids.add(origUid != 0 ? origUid : st.syntheticUid++);
        st.extraNames.add(opName);
    }

    /**
     * Expands one {@code LK_LISN} (type 13) into a standard conducted-EMC
     * network (L_line, C_meas, R_meas, C_line, R_damp) and exposes
     * {@code <name>_meas} as a named probe signal.
     */
    private static void appendLisnSubcircuit(
            SubcircuitExpansionState st, CircuitModel.ComponentData lisn,
            int lineNode, int eutNode, Map<String, Integer> extraSignalLabels) {
        double[] mp = extractComponentParameters(lisn);
        int preset = (mp.length > 0 && Double.isFinite(mp[0])) ? (int) Math.round(mp[0]) : 0;

        // Default presets: 0=CISPR 16-1-2 (50uH/50Ohm), 1=CISPR 25 (5uH/50Ohm), 2=MIL-STD-461 (50uH/0.25uF)
        double defL = switch (preset) {
            case 1 -> 5e-6;
            default -> 50e-6;
        };
        double defCmeas = switch (preset) {
            case 2 -> 0.25e-6;
            default -> 0.1e-6;
        };
        double defRmeas = 50.0;
        double defCline = switch (preset) {
            case 2 -> 8e-6;
            default -> 1e-6;
        };
        double defRdamp = switch (preset) {
            case 1 -> 1.0;
            case 2 -> 0.01;
            default -> 5.0;
        };

        boolean custom = (preset == 3);
        double lLine = (custom && mp.length > 1 && Double.isFinite(mp[1]) && mp[1] > 0) ? mp[1] : defL;
        double cMeas = (custom && mp.length > 2 && Double.isFinite(mp[2]) && mp[2] > 0) ? mp[2] : defCmeas;
        double rMeas = (custom && mp.length > 3 && Double.isFinite(mp[3]) && mp[3] > 0) ? mp[3] : defRmeas;
        double cLine = (custom && mp.length > 4 && Double.isFinite(mp[4]) && mp[4] > 0) ? mp[4] : defCline;
        double rDamp = (custom && mp.length > 5 && Double.isFinite(mp[5]) && mp[5] > 0) ? mp[5] : defRdamp;

        String name = lisn.getName() != null ? lisn.getName() : "LISN";
        long origUid = lisn.getUniqueObjectIdentifier();
        int nMeas = ++st.maxNodeIndex;
        int nDamp = ++st.maxNodeIndex;
        st.ensureCapacity(5);

        // 1. Line series inductor L_line (carries original UID and name)
        int lIdx = st.elementCount++;
        st.types[lIdx] = CircuitTypCore.LK_L;
        st.nodeX[lIdx] = lineNode;
        st.nodeY[lIdx] = eutNode;
        st.voltageSourceNumbers[lIdx] = -1;
        st.params[lIdx] = new double[]{lLine};
        st.extraUids.add(origUid != 0 ? origUid : st.syntheticUid++);
        st.extraNames.add(name);

        // 2. Measurement coupling capacitor C_meas (eutNode -> nMeas)
        int cmIdx = st.elementCount++;
        st.types[cmIdx] = CircuitTypCore.LK_C;
        st.nodeX[cmIdx] = eutNode;
        st.nodeY[cmIdx] = nMeas;
        st.voltageSourceNumbers[cmIdx] = -1;
        st.params[cmIdx] = new double[]{cMeas};
        st.extraUids.add(st.syntheticUid++);
        st.extraNames.add(name + " Cmeas");

        // 3. Measurement termination resistor R_meas (nMeas -> GND)
        int rmIdx = st.elementCount++;
        st.types[rmIdx] = CircuitTypCore.LK_R;
        st.nodeX[rmIdx] = nMeas;
        st.nodeY[rmIdx] = 0;
        st.voltageSourceNumbers[rmIdx] = -1;
        st.params[rmIdx] = new double[40];
        st.params[rmIdx][ResistorParameters.INDEX_RESISTANCE] = rMeas;
        st.extraUids.add(st.syntheticUid++);
        st.extraNames.add(name + " Rmeas");

        // 4. Line decoupling capacitor C_line (lineNode -> nDamp)
        int clIdx = st.elementCount++;
        st.types[clIdx] = CircuitTypCore.LK_C;
        st.nodeX[clIdx] = lineNode;
        st.nodeY[clIdx] = nDamp;
        st.voltageSourceNumbers[clIdx] = -1;
        st.params[clIdx] = new double[]{cLine};
        st.extraUids.add(st.syntheticUid++);
        st.extraNames.add(name + " Cline");

        // 5. Supply damping resistor R_damp (nDamp -> GND)
        int rdIdx = st.elementCount++;
        st.types[rdIdx] = CircuitTypCore.LK_R;
        st.nodeX[rdIdx] = nDamp;
        st.nodeY[rdIdx] = 0;
        st.voltageSourceNumbers[rdIdx] = -1;
        st.params[rdIdx] = new double[40];
        st.params[rdIdx][ResistorParameters.INDEX_RESISTANCE] = rDamp;
        st.extraUids.add(st.syntheticUid++);
        st.extraNames.add(name + " Rdamp");

        extraSignalLabels.put(name + "_meas", nMeas);
    }

    /**
     * Expands one {@code LK_MOTOR_PMSM} (type 15) into three Thevenin/companion
     * stator phase branches ({@code R_s} + constant stamped {@code L_base} +
     * dynamic back-EMF voltage source {@code e_k}) in Star-Floating, Star-Neutral,
     * or Delta topology.
     */
    private static CircuitNetlist.MachineBinding appendPmsmSubcircuit(
            SubcircuitExpansionState st,
            CircuitModel.ComponentData motor,
            int nU, int nV, int nW, int nN) {
        final double[] mp = gecko.core.machine.PmsmParameters.extractArray(motor);
        final double rs = gecko.core.machine.PmsmParameters.rs(mp);
        final String lutCsv = gecko.core.machine.PmsmParameters.extractLutCsv(motor);
        final double lBase = gecko.core.machine.PmsmParameters.computeBaseInductance(mp, lutCsv);
        final double ia0 = gecko.core.machine.PmsmParameters.ia0(mp);
        final double ib0 = gecko.core.machine.PmsmParameters.ib0(mp);
        final double[] i0 = {ia0, ib0, -(ia0 + ib0)};
        final double psiM = gecko.core.machine.PmsmParameters.fluxLinkage(mp);
        final int p = gecko.core.machine.PmsmParameters.polePairs(mp);
        final double omegaE0 = gecko.core.machine.PmsmParameters.omega0(mp) * p;
        final double thetaE0 = gecko.core.machine.PmsmParameters.theta0(mp) * p;
        final gecko.core.machine.BackEmfProfile bemf = gecko.core.machine.PmsmParameters.createBackEmfProfile(mp);
        final double[] f0 = bemf.normalizedPhaseEmf(thetaE0);
        final gecko.core.machine.WindingConnection conn = gecko.core.machine.PmsmParameters.windingConnection(mp);

        final String name = motor.getName() != null ? motor.getName() : "PMSM";
        final long origUid = motor.getUniqueObjectIdentifier();
        final String[] phaseSuffix = {"a", "b", "c"};

        final int[] startNodes;
        final int[] endNodes;
        final boolean addBleed;
        if (conn == gecko.core.machine.WindingConnection.DELTA) {
            startNodes = new int[]{nU, nV, nW};
            endNodes = new int[]{nV, nW, nU};
            addBleed = false;
        } else if (conn == gecko.core.machine.WindingConnection.STAR_NEUTRAL && nN >= 0) {
            startNodes = new int[]{nU, nV, nW};
            endNodes = new int[]{nN, nN, nN};
            addBleed = false;
        } else {
            final int nStar = ++st.maxNodeIndex;
            startNodes = new int[]{nU, nV, nW};
            endNodes = new int[]{nStar, nStar, nStar};
            addBleed = true;
        }

        st.ensureCapacity(addBleed ? 10 : 9);
        final int[] rIndices = new int[3];
        final int[] lIndices = new int[3];
        final int[] eIndices = new int[3];

        for (int k = 0; k < 3; k++) {
            final int nMid1 = ++st.maxNodeIndex;
            final int nMid2 = ++st.maxNodeIndex;

            final int rIdx = st.elementCount++;
            st.types[rIdx] = CircuitTypCore.LK_R;
            st.nodeX[rIdx] = startNodes[k];
            st.nodeY[rIdx] = nMid1;
            st.voltageSourceNumbers[rIdx] = -1;
            st.params[rIdx] = new double[40];
            st.params[rIdx][ResistorParameters.INDEX_RESISTANCE] = rs;
            st.extraUids.add(k == 0 && origUid != 0 ? origUid : st.syntheticUid++);
            st.extraNames.add(k == 0 ? name : name + " R" + phaseSuffix[k]);
            rIndices[k] = rIdx;

            final int lIdx = st.elementCount++;
            st.types[lIdx] = CircuitTypCore.LK_L;
            st.nodeX[lIdx] = nMid1;
            st.nodeY[lIdx] = nMid2;
            st.voltageSourceNumbers[lIdx] = -1;
            st.params[lIdx] = new double[40];
            st.params[lIdx][0] = lBase;
            st.params[lIdx][1] = i0[k];
            st.params[lIdx][3] = i0[k];
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " L" + phaseSuffix[k]);
            lIndices[k] = lIdx;

            final int eIdx = st.elementCount++;
            st.types[eIdx] = CircuitTypCore.LK_U;
            st.nodeX[eIdx] = nMid2;
            st.nodeY[eIdx] = endNodes[k];
            st.voltageSourceNumbers[eIdx] = ++st.voltageSourceCount;
            st.params[eIdx] = new double[40];
            st.params[eIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_DC;
            st.params[eIdx][SourceParameters.INDEX_VALUE_DC] = omegaE0 * psiM * f0[k];
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " E" + phaseSuffix[k]);
            eIndices[k] = eIdx;
        }

        if (addBleed) {
            // High-value bleed resistor keeps the internal star node well-conditioned
            // when all inverter switches are open during dead-time or fault tests.
            final int bIdx = st.elementCount++;
            st.types[bIdx] = CircuitTypCore.LK_R;
            st.nodeX[bIdx] = endNodes[0];
            st.nodeY[bIdx] = 0;
            st.voltageSourceNumbers[bIdx] = -1;
            st.params[bIdx] = new double[40];
            st.params[bIdx][ResistorParameters.INDEX_RESISTANCE] = 1.0e9;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " Rbleed");
        }

        final String[] ps = motor.getParameterStrings();
        final String extTorque = cleanOptLabelOrParam(ps, 0, motor, "extTorqueSignal");
        final String extLock = cleanOptLabelOrParam(ps, 1, motor, "extLockSignal");

        return new CircuitNetlist.MachineBinding(
                name, origUid, CircuitTypCore.LK_MOTOR_PMSM,
                rIndices, lIndices, eIndices,
                startNodes, endNodes, conn, extTorque, extLock);
    }

    /**
     * Expands one 3-phase asynchronous / induction machine ({@code LK_MOTOR_IMA} [18],
     * {@code LK_MOTOR_IMC} [20], or {@code LK_MOTOR_IMSAT} [21]) into three companion
     * stator phase branches ({@code R_s} + constant stamped {@code L_base} + dynamic
     * residual-flux EMF source {@code e_k}) in Star-Floating, Star-Neutral, or Delta topology.
     */
    private static CircuitNetlist.MachineBinding appendInductionMotorSubcircuit(
            SubcircuitExpansionState st,
            CircuitModel.ComponentData motor,
            int nU, int nV, int nW, int nN) {
        final double[] mp = gecko.core.machine.InductionMachineParameters.extractArray(motor);
        final double rs = gecko.core.machine.InductionMachineParameters.rs(mp);
        final double lBase = gecko.core.machine.InductionMachineParameters.baseStatorInductance(mp);
        final double ia0 = gecko.core.machine.InductionMachineParameters.ia0(mp);
        final double ib0 = gecko.core.machine.InductionMachineParameters.ib0(mp);
        final double[] i0 = {ia0, ib0, -(ia0 + ib0)};
        final gecko.core.machine.WindingConnection conn =
                gecko.core.machine.InductionMachineParameters.windingConnection(mp);
        final CircuitTypCore motorTyp = CircuitTypCore.fromTypeNumber(motor.getType());

        final String name = motor.getName() != null ? motor.getName() : "IM";
        final long origUid = motor.getUniqueObjectIdentifier();
        final String[] phaseSuffix = {"a", "b", "c"};

        final int[] startNodes;
        final int[] endNodes;
        final boolean addBleed;
        if (conn == gecko.core.machine.WindingConnection.DELTA) {
            startNodes = new int[]{nU, nV, nW};
            endNodes = new int[]{nV, nW, nU};
            addBleed = false;
        } else if (conn == gecko.core.machine.WindingConnection.STAR_NEUTRAL && nN >= 0) {
            startNodes = new int[]{nU, nV, nW};
            endNodes = new int[]{nN, nN, nN};
            addBleed = false;
        } else {
            final int nStar = ++st.maxNodeIndex;
            startNodes = new int[]{nU, nV, nW};
            endNodes = new int[]{nStar, nStar, nStar};
            addBleed = true;
        }

        st.ensureCapacity(addBleed ? 10 : 9);
        final int[] rIndices = new int[3];
        final int[] lIndices = new int[3];
        final int[] eIndices = new int[3];

        for (int k = 0; k < 3; k++) {
            final int nMid1 = ++st.maxNodeIndex;
            final int nMid2 = ++st.maxNodeIndex;

            final int rIdx = st.elementCount++;
            st.types[rIdx] = CircuitTypCore.LK_R;
            st.nodeX[rIdx] = startNodes[k];
            st.nodeY[rIdx] = nMid1;
            st.voltageSourceNumbers[rIdx] = -1;
            st.params[rIdx] = new double[40];
            st.params[rIdx][ResistorParameters.INDEX_RESISTANCE] = rs;
            st.extraUids.add(k == 0 && origUid != 0 ? origUid : st.syntheticUid++);
            st.extraNames.add(k == 0 ? name : name + " R" + phaseSuffix[k]);
            rIndices[k] = rIdx;

            final int lIdx = st.elementCount++;
            st.types[lIdx] = CircuitTypCore.LK_L;
            st.nodeX[lIdx] = nMid1;
            st.nodeY[lIdx] = nMid2;
            st.voltageSourceNumbers[lIdx] = -1;
            st.params[lIdx] = new double[40];
            st.params[lIdx][0] = lBase;
            st.params[lIdx][1] = i0[k];
            st.params[lIdx][3] = i0[k];
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " L" + phaseSuffix[k]);
            lIndices[k] = lIdx;

            final int eIdx = st.elementCount++;
            st.types[eIdx] = CircuitTypCore.LK_U;
            st.nodeX[eIdx] = nMid2;
            st.nodeY[eIdx] = endNodes[k];
            st.voltageSourceNumbers[eIdx] = ++st.voltageSourceCount;
            st.params[eIdx] = new double[40];
            st.params[eIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_DC;
            st.params[eIdx][SourceParameters.INDEX_VALUE_DC] = 0.0;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " E" + phaseSuffix[k]);
            eIndices[k] = eIdx;
        }

        if (addBleed) {
            final int bIdx = st.elementCount++;
            st.types[bIdx] = CircuitTypCore.LK_R;
            st.nodeX[bIdx] = endNodes[0];
            st.nodeY[bIdx] = 0;
            st.voltageSourceNumbers[bIdx] = -1;
            st.params[bIdx] = new double[40];
            st.params[bIdx][ResistorParameters.INDEX_RESISTANCE] = 1.0e9;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " Rbleed");
        }

        final String[] ps = motor.getParameterStrings();
        final String extTorque = cleanOptLabelOrParam(ps, 0, motor, "extTorqueSignal");
        final String extLock = cleanOptLabelOrParam(ps, 1, motor, "extLockSignal");

        return new CircuitNetlist.MachineBinding(
                name, origUid, motorTyp,
                rIndices, lIndices, eIndices,
                startNodes, endNodes, conn, extTorque, extLock);
    }

    /**
     * Expands one brushed DC or universal AC/DC motor ({@code LK_MOTOR} [14] or
     * {@code LK_MOTOR_PERM} [51]) into 1 branch (PM, Series, Universal AC) or
     * 2 branches (Separately Excited 4-pin or Shunt parallel 2-pin), plus an
     * optional parallel core-loss resistor {@code R_fe} across AC terminals in
     * {@code UNIVERSAL_AC} mode.
     */
    private static CircuitNetlist.MachineBinding appendDcMotorSubcircuit(
            SubcircuitExpansionState st,
            CircuitModel.ComponentData motor,
            int nA1, int nA2, int nFp, int nFm) {
        final boolean pmType = motor.getType() == CircuitTypCore.LK_MOTOR_PERM.getTypeNumber();
        final double[] mp = gecko.core.machine.DcMachineParameters.extractArray(motor);
        final int mode = gecko.core.machine.DcMachineParameters.excitationMode(mp, pmType);
        final boolean isSeriesOrUniv = mode == gecko.core.machine.DcMachineParameters.MODE_SERIES_DC
                || mode == gecko.core.machine.DcMachineParameters.MODE_UNIVERSAL_AC;
        final boolean twoBranches = mode == gecko.core.machine.DcMachineParameters.MODE_SEPARATE
                || mode == gecko.core.machine.DcMachineParameters.MODE_SHUNT_DC;
        final int nBranches = twoBranches ? 2 : 1;

        final double ra = gecko.core.machine.DcMachineParameters.ra(mp);
        final double rf = gecko.core.machine.DcMachineParameters.rf(mp, mode);
        final double r0 = isSeriesOrUniv ? (ra + rf) : ra;
        final double lBase0 = gecko.core.machine.DcMachineParameters.baseArmatureInductance(mp, pmType);
        final double lBase1 = gecko.core.machine.DcMachineParameters.baseFieldInductance(mp);
        final double ia0 = gecko.core.machine.DcMachineParameters.ia0(mp);
        final double if0 = isSeriesOrUniv ? ia0 : gecko.core.machine.DcMachineParameters.if0(mp);
        final double rc = gecko.core.machine.DcMachineParameters.coreLossRc(mp);
        final boolean addParallelRc = mode == gecko.core.machine.DcMachineParameters.MODE_UNIVERSAL_AC && rc > 0.0;

        final CircuitTypCore motorTyp = CircuitTypCore.fromTypeNumber(motor.getType());
        final String name = motor.getName() != null ? motor.getName() : "M_DC";
        final long origUid = motor.getUniqueObjectIdentifier();

        final int[] startNodes;
        final int[] endNodes;
        if (mode == gecko.core.machine.DcMachineParameters.MODE_SEPARATE && nFp >= 0 && nFm >= 0) {
            startNodes = new int[]{nA1, nFp};
            endNodes = new int[]{nA2, nFm};
        } else if (mode == gecko.core.machine.DcMachineParameters.MODE_SHUNT_DC) {
            startNodes = new int[]{nA1, nA1};
            endNodes = new int[]{nA2, nA2};
        } else {
            startNodes = new int[]{nA1};
            endNodes = new int[]{nA2};
        }

        st.ensureCapacity(nBranches * 3 + (addParallelRc ? 1 : 0));
        final int[] rIndices = new int[nBranches];
        final int[] lIndices = new int[nBranches];
        final int[] eIndices = new int[nBranches];

        for (int k = 0; k < nBranches; k++) {
            final int nMid1 = ++st.maxNodeIndex;
            final int nMid2 = ++st.maxNodeIndex;
            final String suffix = k == 0 ? "a" : "f";
            final double rVal = k == 0 ? r0 : rf;
            final double lVal = k == 0 ? lBase0 : lBase1;
            final double iInit = k == 0 ? ia0 : if0;

            final int rIdx = st.elementCount++;
            st.types[rIdx] = CircuitTypCore.LK_R;
            st.nodeX[rIdx] = startNodes[k];
            st.nodeY[rIdx] = nMid1;
            st.voltageSourceNumbers[rIdx] = -1;
            st.params[rIdx] = new double[40];
            st.params[rIdx][ResistorParameters.INDEX_RESISTANCE] = rVal;
            st.extraUids.add(k == 0 && origUid != 0 ? origUid : st.syntheticUid++);
            st.extraNames.add(k == 0 ? name : name + " R" + suffix);
            rIndices[k] = rIdx;

            final int lIdx = st.elementCount++;
            st.types[lIdx] = CircuitTypCore.LK_L;
            st.nodeX[lIdx] = nMid1;
            st.nodeY[lIdx] = nMid2;
            st.voltageSourceNumbers[lIdx] = -1;
            st.params[lIdx] = new double[40];
            st.params[lIdx][0] = lVal;
            st.params[lIdx][1] = iInit;
            st.params[lIdx][3] = iInit;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " L" + suffix);
            lIndices[k] = lIdx;

            final int eIdx = st.elementCount++;
            st.types[eIdx] = CircuitTypCore.LK_U;
            st.nodeX[eIdx] = nMid2;
            st.nodeY[eIdx] = endNodes[k];
            st.voltageSourceNumbers[eIdx] = ++st.voltageSourceCount;
            st.params[eIdx] = new double[40];
            st.params[eIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_DC;
            st.params[eIdx][SourceParameters.INDEX_VALUE_DC] = 0.0;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " E" + suffix);
            eIndices[k] = eIdx;
        }

        if (addParallelRc) {
            final int rcIdx = st.elementCount++;
            st.types[rcIdx] = CircuitTypCore.LK_R;
            st.nodeX[rcIdx] = nA1;
            st.nodeY[rcIdx] = nA2;
            st.voltageSourceNumbers[rcIdx] = -1;
            st.params[rcIdx] = new double[40];
            st.params[rcIdx][ResistorParameters.INDEX_RESISTANCE] = rc;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " Rfe");
        }

        final String[] ps = motor.getParameterStrings();
        final String extTorque = cleanOptLabelOrParam(ps, 0, motor, "extTorqueSignal");
        final String extLock = cleanOptLabelOrParam(ps, 1, motor, "extLockSignal");

        return new CircuitNetlist.MachineBinding(
                name, origUid, motorTyp,
                rIndices, lIndices, eIndices,
                startNodes, endNodes, gecko.core.machine.WindingConnection.STAR_FLOATING,
                extTorque, extLock);
    }

    /**
     * Expands one 5-terminal wound-rotor synchronous machine ({@code LK_MOTOR_SMSALIENT} [16]
     * or {@code LK_MOTOR_SMROUND} [17]) into three stator phase branches plus a 4th rotor
     * field branch ({@code F+ -> F-}).
     */
    private static CircuitNetlist.MachineBinding appendWoundRotorSmSubcircuit(
            SubcircuitExpansionState st,
            CircuitModel.ComponentData motor,
            int nU, int nV, int nW, int nFp, int nFm, int nN,
            boolean roundRotor) {
        final double[] mp = gecko.core.machine.SynchronousMachineParameters.extractArray(motor);
        final double rs = gecko.core.machine.SynchronousMachineParameters.rs(mp);
        final double lBaseS = gecko.core.machine.SynchronousMachineParameters.computeStatorBaseInductance(mp, roundRotor);
        final double rf = gecko.core.machine.SynchronousMachineParameters.rf(mp);
        final double lBaseF = gecko.core.machine.SynchronousMachineParameters.computeFieldBaseInductance(mp);
        final double ia0 = gecko.core.machine.SynchronousMachineParameters.ia0(mp);
        final double ib0 = gecko.core.machine.SynchronousMachineParameters.ib0(mp);
        final double if0 = gecko.core.machine.SynchronousMachineParameters.if0(mp);
        final double[] i0 = {ia0, ib0, -(ia0 + ib0), if0};
        final gecko.core.machine.WindingConnection conn =
                gecko.core.machine.SynchronousMachineParameters.windingConnection(mp);

        final String name = motor.getName() != null ? motor.getName() : "SM";
        final long origUid = motor.getUniqueObjectIdentifier();
        final String[] suffix = {"a", "b", "c", "f"};

        final int[] startNodes = new int[4];
        final int[] endNodes = new int[4];
        final boolean addBleed;
        startNodes[0] = nU;
        startNodes[1] = nV;
        startNodes[2] = nW;
        startNodes[3] = nFp;
        endNodes[3] = nFm;
        if (conn == gecko.core.machine.WindingConnection.DELTA) {
            endNodes[0] = nV;
            endNodes[1] = nW;
            endNodes[2] = nU;
            addBleed = false;
        } else if (conn == gecko.core.machine.WindingConnection.STAR_NEUTRAL && nN >= 0) {
            endNodes[0] = nN;
            endNodes[1] = nN;
            endNodes[2] = nN;
            addBleed = false;
        } else {
            final int nStar = ++st.maxNodeIndex;
            endNodes[0] = nStar;
            endNodes[1] = nStar;
            endNodes[2] = nStar;
            addBleed = true;
        }

        st.ensureCapacity(addBleed ? 13 : 12);
        final int[] rIndices = new int[4];
        final int[] lIndices = new int[4];
        final int[] eIndices = new int[4];

        for (int k = 0; k < 4; k++) {
            final int nMid1 = ++st.maxNodeIndex;
            final int nMid2 = ++st.maxNodeIndex;
            final double rVal = k == 3 ? rf : rs;
            final double lVal = k == 3 ? lBaseF : lBaseS;

            final int rIdx = st.elementCount++;
            st.types[rIdx] = CircuitTypCore.LK_R;
            st.nodeX[rIdx] = startNodes[k];
            st.nodeY[rIdx] = nMid1;
            st.voltageSourceNumbers[rIdx] = -1;
            st.params[rIdx] = new double[40];
            st.params[rIdx][ResistorParameters.INDEX_RESISTANCE] = rVal;
            st.extraUids.add(k == 0 && origUid != 0 ? origUid : st.syntheticUid++);
            st.extraNames.add(k == 0 ? name : name + " R" + suffix[k]);
            rIndices[k] = rIdx;

            final int lIdx = st.elementCount++;
            st.types[lIdx] = CircuitTypCore.LK_L;
            st.nodeX[lIdx] = nMid1;
            st.nodeY[lIdx] = nMid2;
            st.voltageSourceNumbers[lIdx] = -1;
            st.params[lIdx] = new double[40];
            st.params[lIdx][0] = lVal;
            st.params[lIdx][1] = i0[k];
            st.params[lIdx][3] = i0[k];
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " L" + suffix[k]);
            lIndices[k] = lIdx;

            final int eIdx = st.elementCount++;
            st.types[eIdx] = CircuitTypCore.LK_U;
            st.nodeX[eIdx] = nMid2;
            st.nodeY[eIdx] = endNodes[k];
            st.voltageSourceNumbers[eIdx] = ++st.voltageSourceCount;
            st.params[eIdx] = new double[40];
            st.params[eIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_DC;
            st.params[eIdx][SourceParameters.INDEX_VALUE_DC] = 0.0;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " E" + suffix[k]);
            eIndices[k] = eIdx;
        }

        if (addBleed) {
            final int bIdx = st.elementCount++;
            st.types[bIdx] = CircuitTypCore.LK_R;
            st.nodeX[bIdx] = endNodes[0];
            st.nodeY[bIdx] = 0;
            st.voltageSourceNumbers[bIdx] = -1;
            st.params[bIdx] = new double[40];
            st.params[bIdx][ResistorParameters.INDEX_RESISTANCE] = 1.0e9;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " Rbleed");
        }

        final String[] ps = motor.getParameterStrings();
        final String extTorque = cleanOptLabelOrParam(ps, 0, motor, "extTorqueSignal");
        final String extLock = cleanOptLabelOrParam(ps, 1, motor, "extLockSignal");

        return new CircuitNetlist.MachineBinding(
                name, origUid,
                roundRotor ? CircuitTypCore.LK_MOTOR_SMROUND : CircuitTypCore.LK_MOTOR_SMSALIENT,
                rIndices, lIndices, eIndices,
                startNodes, endNodes, conn, extTorque, extLock);
    }

    /**
     * Expands one {@code LK_INV_AVG} (type 54) into three duty-controlled phase
     * voltage sources ({@code d_k * V_dc}) with series on-resistance {@code rOn}
     * and one power-conserving DC-link current source ({@code sum d_k * i_k}).
     */
    private static CircuitNetlist.AvgInverterBinding appendAvgInverterSubcircuit(
            SubcircuitExpansionState st,
            CircuitModel.ComponentData inv,
            int nDcP, int nDcM, int nU, int nV, int nW) {
        final double[] p = extractComponentParameters(inv);
        final double rOn = (p.length > 0 && Double.isFinite(p[0]) && p[0] > 0.0) ? p[0] : 1.0e-3;
        final double deadTime = (p.length > 1 && Double.isFinite(p[1]) && p[1] >= 0.0) ? p[1] : 0.0;
        final double fPwm = (p.length > 2 && Double.isFinite(p[2]) && p[2] > 0.0) ? p[2] : 10_000.0;

        final String name = inv.getName() != null ? inv.getName() : "INV_AVG";
        final long origUid = inv.getUniqueObjectIdentifier();
        final int[] phaseNodes = {nU, nV, nW};
        final String[] suffix = {"U", "V", "W"};

        st.ensureCapacity(7);
        final int[] eIndices = new int[3];
        final int[] rIndices = new int[3];

        for (int k = 0; k < 3; k++) {
            final int nMid = ++st.maxNodeIndex;

            final int eIdx = st.elementCount++;
            st.types[eIdx] = CircuitTypCore.LK_U;
            st.nodeX[eIdx] = nMid;
            st.nodeY[eIdx] = nDcM;
            st.voltageSourceNumbers[eIdx] = ++st.voltageSourceCount;
            st.params[eIdx] = new double[40];
            st.params[eIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_DC;
            st.params[eIdx][SourceParameters.INDEX_VALUE_DC] = 0.0;
            st.extraUids.add(st.syntheticUid++);
            st.extraNames.add(name + " E" + suffix[k]);
            eIndices[k] = eIdx;

            final int rIdx = st.elementCount++;
            st.types[rIdx] = CircuitTypCore.LK_R;
            st.nodeX[rIdx] = nMid;
            st.nodeY[rIdx] = phaseNodes[k];
            st.voltageSourceNumbers[rIdx] = -1;
            st.params[rIdx] = new double[40];
            st.params[rIdx][ResistorParameters.INDEX_RESISTANCE] = rOn;
            st.extraUids.add(k == 0 && origUid != 0 ? origUid : st.syntheticUid++);
            st.extraNames.add(k == 0 ? name : name + " R" + suffix[k]);
            rIndices[k] = rIdx;
        }

        final int iDcIdx = st.elementCount++;
        st.types[iDcIdx] = CircuitTypCore.LK_I;
        st.nodeX[iDcIdx] = nDcP;
        st.nodeY[iDcIdx] = nDcM;
        st.voltageSourceNumbers[iDcIdx] = -1;
        st.params[iDcIdx] = new double[40];
        st.params[iDcIdx][SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_DC;
        st.params[iDcIdx][SourceParameters.INDEX_VALUE_DC] = 0.0;
        st.extraUids.add(st.syntheticUid++);
        st.extraNames.add(name + " Idc");

        final String[] ps = inv.getParameterStrings();
        final String dU = cleanOptLabelOrParam(ps, 0, inv, "dutySignalU");
        final String dV = cleanOptLabelOrParam(ps, 1, inv, "dutySignalV");
        final String dW = cleanOptLabelOrParam(ps, 2, inv, "dutySignalW");
        final String en = cleanOptLabelOrParam(ps, 3, inv, "enableSignal");

        return new CircuitNetlist.AvgInverterBinding(
                name, origUid, eIndices, rIndices, iDcIdx, nDcP, nDcM, dU, dV, dW, en, rOn, deadTime, fPwm);
    }

    private static String cleanOptLabelOrParam(final String[] ps, final int idx,
                                                 final CircuitModel.ComponentData comp,
                                                 final String paramKey) {
        final String fromPs = cleanOptLabel(ps, idx);
        if (fromPs != null) {
            return fromPs;
        }
        if (comp != null && comp.getParameters() != null) {
            final Object val = comp.getParameters().get(paramKey);
            if (val instanceof String s && isValidLabel(s)) {
                return s.trim().replaceFirst("^/+", "");
            }
        }
        return null;
    }

    private static String cleanOptLabel(final String[] ps, final int idx) {
        if (ps == null || idx >= ps.length || !isValidLabel(ps[idx])) {
            return null;
        }
        return ps[idx].trim().replaceFirst("^/+", "");
    }

    /**
     * Prevents degenerate grounded TH_AMBIENT elements (nodeX == 0 and nodeY == 0)
     * from creating a singular 0 - 0 = 0 voltage-source row in the MNA matrix, and
     * renumbers remaining voltage-source indices densely.
     */
    private static int guardDegenerateThermalAmbient(
            CircuitTypCore[] types, int[] nodeX, int[] nodeY, int[] voltageSourceNumbers) {
        boolean modified = false;
        for (int i = 0; i < types.length; i++) {
            if (types[i] == CircuitTypCore.TH_AMBIENT && nodeX[i] == 0 && nodeY[i] == 0) {
                types[i] = CircuitTypCore.TH_GLOBAL_TERMINAL;
                voltageSourceNumbers[i] = -1;
                modified = true;
            }
        }
        int count = 0;
        if (modified) {
            for (int i = 0; i < types.length; i++) {
                if (types[i] != null && types[i].requiresVoltageSourceHandling()) {
                    voltageSourceNumbers[i] = ++count;
                } else {
                    voltageSourceNumbers[i] = -1;
                }
            }
        } else {
            for (int v : voltageSourceNumbers) {
                if (v > count) {
                    count = v;
                }
            }
        }
        return count;
    }

    /**
     * Extracts simulation parameter array (up to 40 parameters) for a circuit element.
     * Merges raw parameters array, indexed map parameters ("param0".."param39"),
     * and named primary parameters.
     *
     * @param comp component data from the circuit model
     * @return array of 40 parameters ready for MNA matrix stamping
     */
    private static double[] extractComponentParameters(CircuitModel.ComponentData comp) {
        double[] raw = comp.getRawParameters();
        int maxIdx = raw != null ? Math.min(raw.length, 40) - 1 : -1;
        for (int p = 0; p < 40; p++) {
            if (comp.getParameters().get("param" + p) instanceof Number) {
                maxIdx = Math.max(maxIdx, p);
            }
        }
        String primaryKey = CircuitModel.ComponentData.resolveParameterKey(comp.getType());
        int primarySlot = CircuitModel.ComponentData.resolveSemanticSlot(comp, primaryKey);
        Object primary = comp.getParameters().get(primaryKey);
        if (primary instanceof Number && primarySlot <= 0) {
            maxIdx = Math.max(maxIdx, 0);
        }
        if (maxIdx < 0) {
            return new double[0];
        }
        double[] paramArray = new double[maxIdx + 1];
        if (raw != null) {
            int copyLen = Math.min(raw.length, paramArray.length);
            System.arraycopy(raw, 0, paramArray, 0, copyLen);
        }
        for (int p = 0; p <= maxIdx; p++) {
            Object val = comp.getParameters().get("param" + p);
            if (val instanceof Number) {
                paramArray[p] = ((Number) val).doubleValue();
            }
        }
        if (primarySlot <= 0 && paramArray[0] == 0.0 && primary instanceof Number) {
            paramArray[0] = ((Number) primary).doubleValue();
        }
        return paramArray;
    }

    /**
     * Build netlist from components that have terminal labels (from .ipes file parsing).
     * Labeled terminals connect by equal label; unlabelled terminals connect through
     * wire topology (union-find over wire points) or coincident terminal points.
     */
    private static CircuitNetlist buildFromComponentsWithLabels(List<CircuitModel.ComponentData> components,
                                                                List<CircuitModel.ConnectionData> connections,
                                                                List<WindingPair> windingPairs,
                                                                List<CircuitModel.ComponentData> mutualCouplers) {
        boolean hasWires = hasSchematicWires(connections);
        boolean hasComplex = hasNonStandardPinComponents(components)
                || components.stream().anyMatch(c -> {
                    CircuitTypCore t = CircuitTypCore.findByTypeNumber(c.getType());
                    return t != null && t.isThermal();
                });

        List<String> buildWarnings = new ArrayList<>();
        List<CircuitModel.ComponentData> branchComponents = new ArrayList<>();
        List<CircuitModel.ComponentData> thermalModules = new ArrayList<>();
        List<CircuitModel.ComponentData> opAmps = new ArrayList<>();
        List<CircuitModel.ComponentData> lisns = new ArrayList<>();
        List<CircuitModel.ComponentData> pmsms = new ArrayList<>();
        List<CircuitModel.ComponentData> woundSms = new ArrayList<>();
        List<CircuitModel.ComponentData> inductionMotors = new ArrayList<>();
        List<CircuitModel.ComponentData> dcMotors = new ArrayList<>();
        List<CircuitModel.ComponentData> avgInvs = new ArrayList<>();
        for (CircuitModel.ComponentData comp : components) {
            if (comp.getType() == CircuitTypCore.TH_MODUL.getTypeNumber()) {
                thermalModules.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_OPV1.getTypeNumber()) {
                opAmps.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_LISN.getTypeNumber()) {
                lisns.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber()) {
                pmsms.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()) {
                woundSms.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_MOTOR_IMA.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_IMC.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber()) {
                inductionMotors.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_MOTOR.getTypeNumber()
                    || comp.getType() == CircuitTypCore.LK_MOTOR_PERM.getTypeNumber()) {
                dcMotors.add(comp);
            } else if (comp.getType() == CircuitTypCore.LK_INV_AVG.getTypeNumber()) {
                avgInvs.add(comp);
            } else if (!isNonBranchComponent(comp.getType())) {
                branchComponents.add(comp);
            }
            // Non-branch types (mutual couplers, terminals) carry no MNA row of
            // their own; couplers are registered by registerMutualCouplers,
            // which warns precisely when one fails to resolve.
        }

        int elementCount = branchComponents.size();
        GridPoint[][] compTerminals = new GridPoint[elementCount][2];
        for (int i = 0; i < elementCount; i++) {
            compTerminals[i] = computeComponentTerminals(branchComponents.get(i));
        }

        // Classic wire topology so unlabelled terminals connect through wires,
        // not only through coincident terminal coordinates
        WireNets wireNets = buildWireNets(connections);

        Map<GridPoint, Integer> terminalUsageCount = new HashMap<>();
        for (CircuitModel.ComponentData comp : components) {
            GridPoint[] terms = computeComponentTerminalsAny(comp);
            int termCount = isGlobalTerminal(comp.getType()) ? 1 : terms.length;
            for (int t = 0; t < termCount; t++) {
                terminalUsageCount.put(terms[t], terminalUsageCount.getOrDefault(terms[t], 0) + 1);
            }
        }

        boolean[] isConnected = new boolean[elementCount];
        for (int i = 0; i < elementCount; i++) {
            if (!hasWires || hasComplex) {
                isConnected[i] = true;
            } else {
                boolean touchesWire = wireNets.touchesWire(compTerminals[i][0]) || wireNets.touchesWire(compTerminals[i][1]);
                boolean isCoincident = terminalUsageCount.getOrDefault(compTerminals[i][0], 0) > 1
                        || terminalUsageCount.getOrDefault(compTerminals[i][1], 0) > 1;
                isConnected[i] = touchesWire || isCoincident;
            }
        }

        Map<String, Integer> labelToNode = new LinkedHashMap<>();
        labelToNode.put("0", 0);
        labelToNode.put("/0", 0);
        labelToNode.put("GND", 0);
        labelToNode.put("gnd", 0);
        int nextNode = 1;

        if (connections != null) {
            for (CircuitModel.ConnectionData conn : connections) {
                if (conn == null) continue;
                String lbl = conn.getLabel();
                if (isValidLabel(lbl) && !isGroundLabel(lbl) && !labelToNode.containsKey(lbl.trim())) {
                    labelToNode.put(lbl.trim(), nextNode++);
                }
            }
        }

        for (int i = 0; i < elementCount; i++) {
            if (hasWires && !isConnected[i]) {
                CircuitModel.ComponentData comp = branchComponents.get(i);
                for (String label : comp.getTerminalXLabels()) {
                    if (isValidLabel(label) && (labelToNode.containsKey(label) || isGroundLabel(label))) {
                        buildWarnings.add("DRC_LABEL_COLLISION: Unattached terminal of component '"
                                + comp.getName() + "' carries net label '" + label
                                + "' which collides with a physically connected net; label ignored.");
                    }
                }
                for (String label : comp.getTerminalYLabels()) {
                    if (isValidLabel(label) && (labelToNode.containsKey(label) || isGroundLabel(label))) {
                        buildWarnings.add("DRC_LABEL_COLLISION: Unattached terminal of component '"
                                + comp.getName() + "' carries net label '" + label
                                + "' which collides with a physically connected net; label ignored.");
                    }
                }
                continue;
            }
            CircuitModel.ComponentData comp = branchComponents.get(i);
            for (String label : comp.getTerminalXLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
            for (String label : comp.getTerminalYLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
        }
        // Register labels from TH_MODUL terminals so expanded Cauer nodes stay queryable
        for (CircuitModel.ComponentData mod : thermalModules) {
            for (String label : mod.getTerminalXLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
            for (String label : mod.getTerminalYLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
        }
        // Register labels from LK_OPV1 terminals (3 schematic pins + optional 4th-pin classic ref label)
        for (CircuitModel.ComponentData op : opAmps) {
            for (String label : op.getTerminalXLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
            for (String label : op.getTerminalYLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
        }
        // Register labels from LK_LISN terminals
        for (CircuitModel.ComponentData lisn : lisns) {
            for (String label : lisn.getTerminalXLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
            for (String label : lisn.getTerminalYLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
        }
        // Register labels from LK_MOTOR_PMSM terminals (U, V, W + optional N)
        for (CircuitModel.ComponentData motor : pmsms) {
            for (String label : motor.getTerminalXLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
            for (String label : motor.getTerminalYLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
        }
        // Register labels from induction motor terminals (U, V, W + optional N)
        for (CircuitModel.ComponentData motor : inductionMotors) {
            for (String label : motor.getTerminalXLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
            for (String label : motor.getTerminalYLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
        }
        // Register labels from DC / Universal motor terminals (A1, A2 + optional F+, F-)
        for (CircuitModel.ComponentData motor : dcMotors) {
            for (String label : motor.getTerminalXLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
            for (String label : motor.getTerminalYLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
        }
        // Register labels from LK_INV_AVG terminals (DC+, DC-, U, V, W)
        for (CircuitModel.ComponentData inv : avgInvs) {
            for (String label : inv.getTerminalXLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
            for (String label : inv.getTerminalYLabels()) {
                if (isValidLabel(label) && !isGroundLabel(label) && !labelToNode.containsKey(label)) {
                    labelToNode.put(label, nextNode++);
                }
            }
        }

        // Map net identities (wire nets and unattached terminal points) to node
        // indices. Two labels sharing one wire net alias to the same node (first wins).
        Map<String, Integer> rootToNode = new HashMap<>();

        for (CircuitModel.ComponentData comp : components) {
            if (isGlobalTerminal(comp.getType())) {
                GridPoint[] terms = computeComponentTerminals(comp);
                rootToNode.put(wireNets.netKey(terms[0]), 0);
            }
        }

        if (connections != null) {
            for (CircuitModel.ConnectionData conn : connections) {
                if (conn == null) continue;
                String lbl = conn.getLabel();
                int[][] pts = conn.getPoints();
                if (isValidLabel(lbl) && pts != null && pts.length > 0) {
                    int node = isGroundLabel(lbl) ? 0 : labelToNode.getOrDefault(lbl.trim(), 0);
                    String root = wireNets.netKey(new GridPoint(pts[0][0], pts[0][1]));
                    Integer existing = rootToNode.putIfAbsent(root, node);
                    if (existing != null && !lbl.trim().isEmpty()) {
                        labelToNode.put(lbl.trim(), existing);
                    }
                }
            }
        }

        for (int i = 0; i < elementCount; i++) {
            if (hasWires && !isConnected[i]) {
                continue;
            }
            CircuitModel.ComponentData comp = branchComponents.get(i);
            String[] xLabels = comp.getTerminalXLabels();
            if (xLabels.length > 0 && isValidLabel(xLabels[0])) {
                String netKey = wireNets.netKey(compTerminals[i][0]);
                int node = isGroundLabel(xLabels[0]) ? 0 : labelToNode.getOrDefault(xLabels[0], 0);
                if (!rootToNode.containsKey(netKey)) {
                    if (node != 0 && wouldShortCircuitBranchInMap(netKey, node, rootToNode, branchComponents, compTerminals, wireNets)) {
                        buildWarnings.add("DRC_LABEL_COLLISION: Net label '" + xLabels[0]
                                + "' on component '" + comp.getName()
                                + "' would short-circuit a branch component across its terminals; isolated on new node.");
                        rootToNode.put(netKey, nextNode++);
                    } else {
                        rootToNode.put(netKey, node);
                    }
                } else if (isGroundLabel(xLabels[0])) {
                    rootToNode.put(netKey, 0);
                } else {
                    labelToNode.put(xLabels[0].trim(), rootToNode.get(netKey));
                }
            }
            String[] yLabels = comp.getTerminalYLabels();
            if (yLabels.length > 0 && isValidLabel(yLabels[0])) {
                String netKey = wireNets.netKey(compTerminals[i][1]);
                int node = isGroundLabel(yLabels[0]) ? 0 : labelToNode.getOrDefault(yLabels[0], 0);
                if (!rootToNode.containsKey(netKey)) {
                    if (node != 0 && wouldShortCircuitBranchInMap(netKey, node, rootToNode, branchComponents, compTerminals, wireNets)) {
                        buildWarnings.add("DRC_LABEL_COLLISION: Net label '" + yLabels[0]
                                + "' on component '" + comp.getName()
                                + "' would short-circuit a branch component across its terminals; isolated on new node.");
                        rootToNode.put(netKey, nextNode++);
                    } else {
                        rootToNode.put(netKey, node);
                    }
                } else if (isGroundLabel(yLabels[0])) {
                    rootToNode.put(netKey, 0);
                } else {
                    labelToNode.put(yLabels[0].trim(), rootToNode.get(netKey));
                }
            }
        }

        if (connections != null) {
            for (CircuitModel.ConnectionData conn : connections) {
                if (conn == null) continue;
                String lbl = conn.getLabel();
                int[][] pts = conn.getPoints();
                if (isValidLabel(lbl) && pts != null && pts.length > 0) {
                    String root = wireNets.netKey(new GridPoint(pts[0][0], pts[0][1]));
                    Integer resolved = rootToNode.get(root);
                    if (resolved != null && !isGroundLabel(lbl)) {
                        labelToNode.put(lbl.trim(), resolved);
                    }
                }
            }
        }

        for (int i = 0; i < elementCount; i++) {
            if (hasWires && !isConnected[i]) {
                continue;
            }
            CircuitModel.ComponentData comp = branchComponents.get(i);
            String[] xLabels = comp.getTerminalXLabels();
            if (xLabels.length == 0 || !isValidLabel(xLabels[0])) {
                String root = wireNets.netKey(compTerminals[i][0]);
                if (!rootToNode.containsKey(root)) {
                    rootToNode.put(root, nextNode++);
                }
            }
            String[] yLabels = comp.getTerminalYLabels();
            if (yLabels.length == 0 || !isValidLabel(yLabels[0])) {
                String root = wireNets.netKey(compTerminals[i][1]);
                if (!rootToNode.containsKey(root)) {
                    rootToNode.put(root, nextNode++);
                }
            }
        }

        int voltageSourceCount = 0;
        int[] voltageSourceNumbers = new int[elementCount];
        CircuitTypCore[] types = new CircuitTypCore[elementCount];

        for (int i = 0; i < elementCount; i++) {
            CircuitModel.ComponentData comp = branchComponents.get(i);
            CircuitTypCore typ = CircuitTypCore.findByTypeNumber(comp.getType());
            if (typ == null) {
                typ = CircuitTypCore.LK_R;
                buildWarnings.add("Component '" + comp.getName() + "' has unknown type "
                        + comp.getType() + " and is simulated as a resistor");
            }
            types[i] = typ;

            if (typ.requiresVoltageSourceHandling()) {
                voltageSourceNumbers[i] = ++voltageSourceCount;
            } else {
                voltageSourceNumbers[i] = -1;
            }
        }

        int[] nodeX = new int[elementCount];
        int[] nodeY = new int[elementCount];
        double[][] params = new double[elementCount][40];

        for (int i = 0; i < elementCount; i++) {
            CircuitModel.ComponentData comp = branchComponents.get(i);

            if (hasWires && !isConnected[i]) {
                nodeX[i] = nextNode++;
                nodeY[i] = nextNode++;
            } else {
                String[] xLabels = comp.getTerminalXLabels();
                if (types[i] == CircuitTypCore.TH_PvCHIP
                        && (xLabels.length == 0 || !isValidLabel(xLabels[0]))
                        && !wireNets.touchesWire(compTerminals[i][0])
                        && terminalUsageCount.getOrDefault(compTerminals[i][0], 0) <= 1) {
                    nodeX[i] = 0;
                } else if (wireNets.touchesWire(compTerminals[i][0])) {
                    nodeX[i] = rootToNode.getOrDefault(wireNets.netKey(compTerminals[i][0]), 0);
                } else if (xLabels.length > 0 && isValidLabel(xLabels[0])) {
                    nodeX[i] = isGroundLabel(xLabels[0]) ? 0 : labelToNode.getOrDefault(xLabels[0], 0);
                } else {
                    nodeX[i] = rootToNode.getOrDefault(wireNets.netKey(compTerminals[i][0]), 0);
                }

                String[] yLabels = comp.getTerminalYLabels();
                if (types[i] == CircuitTypCore.TH_AMBIENT) {
                    nodeY[i] = 0;
                } else if (types[i] == CircuitTypCore.TH_PvCHIP
                        && (yLabels.length == 0 || !isValidLabel(yLabels[0]))
                        && !wireNets.touchesWire(compTerminals[i][1])
                        && terminalUsageCount.getOrDefault(compTerminals[i][1], 0) <= 1) {
                    nodeY[i] = nodeX[i];
                } else if (wireNets.touchesWire(compTerminals[i][1])) {
                    nodeY[i] = rootToNode.getOrDefault(wireNets.netKey(compTerminals[i][1]), 0);
                } else if (yLabels.length > 0 && isValidLabel(yLabels[0])) {
                    nodeY[i] = isGroundLabel(yLabels[0]) ? 0 : labelToNode.getOrDefault(yLabels[0], 0);
                } else {
                    nodeY[i] = rootToNode.getOrDefault(wireNets.netKey(compTerminals[i][1]), 0);
                }
            }

            params[i] = extractComponentParameters(comp);
        }

        // Guard against degenerate grounded TH_AMBIENT (0 - 0 = 0 singular row)
        voltageSourceCount = guardDegenerateThermalAmbient(types, nodeX, nodeY, voltageSourceNumbers);

        int nodeCount = Math.max(nextNode, 1);

        int maxNodeIndex = nodeCount > 0 ? nodeCount - 1 : 0;
        for (int i = 0; i < elementCount; i++) {
            maxNodeIndex = Math.max(maxNodeIndex, Math.max(nodeX[i], nodeY[i]));
        }

        // Expand TH_MODUL (42), LK_OPV1 (22), LK_LISN (13), and LK_MOTOR_PMSM (15) subcircuits
        List<Long> extraUidsList = new ArrayList<>();
        List<String> extraNamesList = new ArrayList<>();
        long syntheticUid = nextSyntheticUid(components);
        List<int[]> opVcvsPairs = new ArrayList<>();
        List<Double> opVcvsGains = new ArrayList<>();
        Map<String, Integer> extraSignalLabels = new LinkedHashMap<>();
        List<CircuitNetlist.MachineBinding> machineBindings = new ArrayList<>();
        List<CircuitNetlist.AvgInverterBinding> avgInverterBindings = new ArrayList<>();
        if (!thermalModules.isEmpty() || !opAmps.isEmpty() || !lisns.isEmpty()
                || !pmsms.isEmpty() || !woundSms.isEmpty() || !inductionMotors.isEmpty()
                || !dcMotors.isEmpty() || !avgInvs.isEmpty()) {
            int[] nextNodeRef = new int[]{Math.max(nextNode, maxNodeIndex + 1)};
            SubcircuitExpansionState st = new SubcircuitExpansionState(
                    types, nodeX, nodeY, voltageSourceNumbers, params,
                    elementCount, maxNodeIndex, voltageSourceCount, syntheticUid,
                    extraUidsList, extraNamesList);
            for (CircuitModel.ComponentData mod : thermalModules) {
                GridPoint[] terms = computeComponentTerminals(mod);
                String[] xl = mod.getTerminalXLabels();
                String[] yl = mod.getTerminalYLabels();
                int chipNode = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int sinkNode = resolvePinNode(terms[1], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                appendThermalModuleSubcircuit(st, mod, chipNode, sinkNode);
            }
            for (CircuitModel.ComponentData op : opAmps) {
                GridPoint[] terms = computeComponentTerminalsAny(op);
                String[] xl = op.getTerminalXLabels();
                String[] yl = op.getTerminalYLabels();
                int nPlus = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nMinus = resolvePinNode(terms[1], xl.length > 1 ? xl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nOut = resolvePinNode(terms[2], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nRef = (yl.length > 1 && isValidLabel(yl[1]))
                        ? (isGroundLabel(yl[1]) ? 0 : labelToNode.getOrDefault(yl[1], 0))
                        : 0;
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                appendOpAmpSubcircuit(st, op, nPlus, nMinus, nOut, nRef, opVcvsPairs, opVcvsGains);
            }
            for (CircuitModel.ComponentData lisn : lisns) {
                GridPoint[] terms = computeComponentTerminals(lisn);
                String[] xl = lisn.getTerminalXLabels();
                String[] yl = lisn.getTerminalYLabels();
                int lineNode = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int eutNode = resolvePinNode(terms[1], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                appendLisnSubcircuit(st, lisn, lineNode, eutNode, extraSignalLabels);
            }
            for (CircuitModel.ComponentData motor : pmsms) {
                GridPoint[] terms = computeComponentTerminalsAny(motor);
                String[] xl = motor.getTerminalXLabels();
                String[] yl = motor.getTerminalYLabels();
                int nU = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nV = resolvePinNode(terms[1], xl.length > 1 ? xl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nW = resolvePinNode(terms[2], xl.length > 2 ? xl[2] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nN = terms.length > 3
                        ? resolvePinNode(terms[3], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef)
                        : -1;
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                machineBindings.add(appendPmsmSubcircuit(st, motor, nU, nV, nW, nN));
            }
            for (CircuitModel.ComponentData motor : woundSms) {
                GridPoint[] terms = computeComponentTerminalsAny(motor);
                String[] xl = motor.getTerminalXLabels();
                String[] yl = motor.getTerminalYLabels();
                int nU = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nV = resolvePinNode(terms[1], xl.length > 1 ? xl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nW = resolvePinNode(terms[2], xl.length > 2 ? xl[2] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nFp = resolvePinNode(terms[3], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nFm = resolvePinNode(terms[4], yl.length > 1 ? yl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nN = terms.length > 5
                        ? resolvePinNode(terms[5], yl.length > 2 ? yl[2] : null, wireNets, rootToNode, labelToNode, nextNodeRef)
                        : -1;
                final boolean roundRotor = motor.getType() == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber();
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                machineBindings.add(appendWoundRotorSmSubcircuit(st, motor, nU, nV, nW, nFp, nFm, nN, roundRotor));
            }
            for (CircuitModel.ComponentData motor : inductionMotors) {
                GridPoint[] terms = computeComponentTerminalsAny(motor);
                String[] xl = motor.getTerminalXLabels();
                String[] yl = motor.getTerminalYLabels();
                int nU = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nV = resolvePinNode(terms[1], xl.length > 1 ? xl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nW = resolvePinNode(terms[2], xl.length > 2 ? xl[2] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nN = terms.length > 3
                        ? resolvePinNode(terms[3], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef)
                        : -1;
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                machineBindings.add(appendInductionMotorSubcircuit(st, motor, nU, nV, nW, nN));
            }
            for (CircuitModel.ComponentData motor : dcMotors) {
                GridPoint[] terms = computeComponentTerminalsAny(motor);
                String[] xl = motor.getTerminalXLabels();
                String[] yl = motor.getTerminalYLabels();
                int nA1;
                int nA2;
                int nFp = -1;
                int nFm = -1;
                if (terms.length > 2) {
                    // 4-pin Separately Excited: X = [A1, A2], Y = [F+, F-]
                    nA1 = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                    nA2 = resolvePinNode(terms[1], xl.length > 1 ? xl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                    nFp = resolvePinNode(terms[2], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                    nFm = resolvePinNode(terms[3], yl.length > 1 ? yl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                } else {
                    // 2-pin: X = [A1], Y = [A2]
                    nA1 = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                    nA2 = resolvePinNode(terms[1], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                }
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                machineBindings.add(appendDcMotorSubcircuit(st, motor, nA1, nA2, nFp, nFm));
            }
            for (CircuitModel.ComponentData inv : avgInvs) {
                GridPoint[] terms = computeComponentTerminalsAny(inv);
                String[] xl = inv.getTerminalXLabels();
                String[] yl = inv.getTerminalYLabels();
                int nDcP = resolvePinNode(terms[0], xl.length > 0 ? xl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nDcM = resolvePinNode(terms[1], xl.length > 1 ? xl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nU = resolvePinNode(terms[2], yl.length > 0 ? yl[0] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nV = resolvePinNode(terms[3], yl.length > 1 ? yl[1] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                int nW = resolvePinNode(terms[4], yl.length > 2 ? yl[2] : null, wireNets, rootToNode, labelToNode, nextNodeRef);
                st.maxNodeIndex = Math.max(st.maxNodeIndex, nextNodeRef[0] - 1);
                avgInverterBindings.add(appendAvgInverterSubcircuit(st, inv, nDcP, nDcM, nU, nV, nW));
            }
            types = st.types;
            nodeX = st.nodeX;
            nodeY = st.nodeY;
            voltageSourceNumbers = st.voltageSourceNumbers;
            params = st.params;
            elementCount = st.elementCount;
            maxNodeIndex = st.maxNodeIndex;
            voltageSourceCount = st.voltageSourceCount;
        }

        boolean hasExplicitGround = false;
        for (CircuitModel.ComponentData comp : components) {
            if (isGlobalTerminal(comp.getType())) {
                hasExplicitGround = true;
                break;
            }
            for (String l : comp.getTerminalXLabels()) {
                if (isGroundLabel(l)) { hasExplicitGround = true; break; }
            }
            if (hasExplicitGround) break;
            for (String l : comp.getTerminalYLabels()) {
                if (isGroundLabel(l)) { hasExplicitGround = true; break; }
            }
            if (hasExplicitGround) break;
        }
        if (!hasExplicitGround && connections != null) {
            for (CircuitModel.ConnectionData conn : connections) {
                if (isGroundLabel(conn.getLabel())) {
                    hasExplicitGround = true;
                    break;
                }
            }
        }

        CircuitNetlist netlist = finishNetlist(types, nodeX, nodeY, voltageSourceNumbers, params,
                maxNodeIndex, voltageSourceCount, elementCount, buildWarnings,
                branchComponents, branchComponents.size(),
                extraUidsList.stream().mapToLong(Long::longValue).toArray(),
                extraNamesList.toArray(new String[0]),
                new ArrayList<>(), new ArrayList<>(), windingPairs, mutualCouplers, hasExplicitGround);

        for (int i = 0; i < opVcvsPairs.size(); i++) {
            netlist.registerVcvs(opVcvsPairs.get(i)[0], opVcvsPairs.get(i)[1], opVcvsGains.get(i));
        }
        for (CircuitNetlist.MachineBinding mb : machineBindings) {
            netlist.registerMachineBinding(mb);
        }
        for (CircuitNetlist.AvgInverterBinding ib : avgInverterBindings) {
            netlist.registerAvgInverterBinding(ib);
        }

        for (Map.Entry<String, Integer> entry : extraSignalLabels.entrySet()) {
            netlist.getLabelResolver().addLabel(entry.getKey(), entry.getValue());
        }

        for (Map.Entry<String, Integer> entry : labelToNode.entrySet()) {
            if (!entry.getKey().isBlank()) {
                netlist.getLabelResolver().addLabel(entry.getKey(), entry.getValue());
            }
        }
        return netlist;
    }

    /**
     * Calculates reference node indices (singularity entries) for all connected subcircuits.
     */
    public static int[] calculateSingularityEntries(int maxNodeIndex, int elementCount, int[] nodeX, int[] nodeY) {
        return calculateSingularityEntries(maxNodeIndex, elementCount, nodeX, nodeY, null, null);
    }

    /**
     * Calculates reference node indices (singularity entries) for all connected subcircuits.
     *
     * Each galvanic island gets exactly one pinned node acting as its 0 V
     * reference. The choice is semantic, not arbitrary, because measured
     * label signals are read relative to it:
     * <ol>
     *   <li>an island containing node 0 pins node 0,</li>
     *   <li>otherwise an island containing the return (nodeY) terminal of a
     *       voltage source pins that terminal, so source-driven potentials
     *       read positive as users expect,</li>
     *   <li>otherwise the lowest-indexed member is pinned (legacy behavior).</li>
     * </ol>
     */
    public static int[] calculateSingularityEntries(int maxNodeIndex, int elementCount, int[] nodeX, int[] nodeY,
                                                    CircuitTypCore[] types, int[] voltageSourceNumbers) {
        if (maxNodeIndex < 0) {
            return new int[]{0};
        }
        DisjointSet<Integer> ds = new DisjointSet<>();
        for (int i = 0; i <= maxNodeIndex; i++) {
            ds.find(i);
        }
        for (int i = 0; i < elementCount; i++) {
            if (nodeX[i] >= 0 && nodeX[i] <= maxNodeIndex && nodeY[i] >= 0 && nodeY[i] <= maxNodeIndex) {
                ds.union(nodeX[i], nodeY[i]);
            }
        }
        int root0 = ds.find(0);
        Map<Integer, Integer> groupToRepresentative = new LinkedHashMap<>();
        groupToRepresentative.put(root0, 0);
        for (int i = 1; i <= maxNodeIndex; i++) {
            int r = ds.find(i);
            if (!groupToRepresentative.containsKey(r)) {
                groupToRepresentative.put(r, i);
            }
        }
        // Prefer a voltage source's return terminal as the island reference so
        // source-driven nets measure positive instead of the reference falling
        // on an arbitrary measured node
        java.util.Set<Integer> overriddenRoots = new java.util.HashSet<>();
        if (types != null && voltageSourceNumbers != null) {
            for (int i = 0; i < elementCount; i++) {
                if (voltageSourceNumbers[i] <= 0 || types[i] == null) {
                    continue;
                }
                int returnNode = nodeY[i];
                if (returnNode <= 0 || returnNode > maxNodeIndex) {
                    continue;
                }
                int r = ds.find(returnNode);
                if (r == root0 || overriddenRoots.contains(r) || !groupToRepresentative.containsKey(r)) {
                    continue;
                }
                groupToRepresentative.put(r, returnNode);
                overriddenRoots.add(r);
            }
        }
        return groupToRepresentative.values().stream().mapToInt(Integer::intValue).toArray();
    }

    private static boolean wouldShortCircuitBranchInDisjointSet(String key, String otherKey,
                                                                DisjointSet<String> ds,
                                                                List<CircuitModel.ComponentData> branchComponents,
                                                                WireNets wireNets) {
        String setA = ds.find(key);
        String setB = ds.find(otherKey);
        if (setA.equals(setB)) {
            return false;
        }
        for (CircuitModel.ComponentData comp : branchComponents) {
            GridPoint[] terms = computeComponentTerminals(comp);
            if (terms.length >= 2) {
                String k0 = ds.find(wireNets.netKey(terms[0]));
                String k1 = ds.find(wireNets.netKey(terms[1]));
                if ((setA.equals(k0) && setB.equals(k1)) || (setA.equals(k1) && setB.equals(k0))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean wouldShortCircuitBranchInMap(String netKey, int candidateNode,
                                                        Map<String, Integer> rootToNode,
                                                        List<CircuitModel.ComponentData> branchComponents,
                                                        GridPoint[][] compTerminals,
                                                        WireNets wireNets) {
        for (int j = 0; j < branchComponents.size(); j++) {
            String k0 = wireNets.netKey(compTerminals[j][0]);
            String k1 = wireNets.netKey(compTerminals[j][1]);
            if (k0.equals(k1)) {
                continue;
            }
            if (netKey.equals(k0)) {
                Integer otherNode = rootToNode.get(k1);
                if (otherNode != null && otherNode == candidateNode) {
                    return true;
                }
            } else if (netKey.equals(k1)) {
                Integer otherNode = rootToNode.get(k0);
                if (otherNode != null && otherNode == candidateNode) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Build netlist with estimated dimensions (backward compatible mode).
     */
    private static CircuitNetlist buildWithEstimatedDimensions(List<CircuitModel.ComponentData> components) {
        int totalComponents = components.size();
        int estimatedNodeCount = Math.max(1, totalComponents / 2 + 1);
        int estimatedVoltageSourceCount = Math.max(0, totalComponents / 5);

        return buildEmpty(
            estimatedNodeCount,
            estimatedVoltageSourceCount,
            totalComponents
        );
    }
}
