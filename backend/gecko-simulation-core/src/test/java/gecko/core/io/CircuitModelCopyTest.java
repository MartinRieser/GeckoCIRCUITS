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
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies exhaustive isolation and thread safety of {@link CircuitModel#deepCopy()}.
 */
class CircuitModelCopyTest {

    private static CircuitModel buildPopulatedModel() {
        CircuitModel model = new CircuitModel();
        model.setSimulationDuration(0.01);
        model.setTimeStep(1e-6);
        model.setPreSimulationTime(0.001);
        model.setPreSimulationTimeStep(5e-7);
        model.setPauseTime(0.005);
        model.setSolverType(SolverType.SOLVER_TRZ);
        model.setFilePath("sample.ipes");
        model.setNativeLibraryDir("/tmp/native");
        model.setFileVersion(215);
        model.setUniqueFileId(42);
        model.setCreationDate("2026-01-01");
        model.setPath("sub/sample.ipes");
        model.setDisplayPixels(20);
        model.setFontSize(14);
        model.setFontType("Monospace");
        model.setWindowWidth(1280);
        model.setWindowHeight(720);
        model.setWorksheetSize("800x600");
        model.setDataContainerSignals(new String[]{"u_out", "i_L"});
        model.setOptimizerParameter("R1", 10.0);
        model.setOptimizerNames(new ArrayList<>(List.of("R1")));
        model.setOptimizerValues(new ArrayList<>(List.of(10.0)));
        model.setExtraToken("customKey", "customVal");
        model.setScripterCode("return yOUT;");
        model.setScripterImports("import java.util.*;");
        model.setScripterDeclarations("double acc = 0;");
        model.setScripterExtraFiles("helper.java");
        model.setFileManagerBlock("<fileManager/>");
        model.addGraphRegister(GraphRegisterData.defaultRegister("osci_1", "Osci 1"));

        CircuitModel.ComponentData r1 = new CircuitModel.ComponentData(1, "R1", 10, 20, 503);
        r1.setRawParameters(new double[]{10.0, 20.0});
        r1.setParameterStrings(new String[]{"10", "20"});
        r1.setNameOpt(new String[]{"optA"});
        r1.setTerminalXLabels(new String[]{"n1"});
        r1.setTerminalYLabels(new String[]{"n2"});
        r1.setRawTerminalXLabels(new String[]{"rn1"});
        r1.setRawTerminalYLabels(new String[]{"rn2"});
        r1.setUniqueObjectIdentifier(1001L);
        r1.setCoupledReferenceID(2002L);
        r1.setEnabledShorted(1);
        r1.setParentSheetIdentifier(3003L);
        r1.addExtraLine("extra 1");
        r1.getParameters().put("nestedArray", new double[]{1.0, 2.0});
        r1.getParameters().put("nestedList", new ArrayList<>(List.of("a", "b")));
        Map<String, Object> nestedMap = new LinkedHashMap<>();
        nestedMap.put("k", 7);
        r1.getParameters().put("nestedMap", nestedMap);
        model.addCircuitComponent(r1);

        CircuitModel.ComponentData ctrl = new CircuitModel.ComponentData(1004, "G1", 30, 40, 0);
        ctrl.setRawParameters(new double[]{2.5});
        model.addControlComponent(ctrl);

        CircuitModel.ComponentData th = new CircuitModel.ComponentData(41, "RTH1", 50, 60, 0);
        th.setRawParameters(new double[]{1.2});
        model.addThermalComponent(th);

        CircuitModel.ComponentData sp = new CircuitModel.ComponentData(99, "SP1", 70, 80, 0);
        model.addSpecialComponent(sp);

        CircuitModel.ConnectionData conn = new CircuitModel.ConnectionData("LK", new int[][]{{10, 20}, {30, 40}});
        conn.setLabel("netA");
        conn.setUniqueObjectIdentifier(5001L);
        conn.setEnabledShorted(1);
        conn.setParentSheetIdentifier(3003L);
        conn.setConnectorType(2);
        model.addConnection(conn);

        return model;
    }

    @Test
    void deepCopyIsolatesAllMutableState() {
        CircuitModel template = buildPopulatedModel();
        CircuitModel copy = template.deepCopy();

        // Scalar & metadata equality
        assertEquals(0.01, copy.getSimulationDuration());
        assertEquals(1e-6, copy.getTimeStep());
        assertEquals(0.001, copy.getPreSimulationTime());
        assertEquals(5e-7, copy.getPreSimulationTimeStep());
        assertEquals(0.005, copy.getPauseTime());
        assertEquals(SolverType.SOLVER_TRZ, copy.getSolverType());
        assertEquals("sample.ipes", copy.getFilePath());
        assertEquals("/tmp/native", copy.getNativeLibraryDir());
        assertEquals(215, copy.getFileVersion());
        assertEquals(42, copy.getUniqueFileId());
        assertEquals("2026-01-01", copy.getCreationDate());
        assertEquals("sub/sample.ipes", copy.getPath());
        assertEquals(20, copy.getDisplayPixels());
        assertEquals(14, copy.getFontSize());
        assertEquals("Monospace", copy.getFontType());
        assertEquals(1280, copy.getWindowWidth());
        assertEquals(720, copy.getWindowHeight());
        assertEquals("800x600", copy.getWorksheetSize());
        assertEquals("return yOUT;", copy.getScripterCode());
        assertEquals("import java.util.*;", copy.getScripterImports());
        assertEquals("double acc = 0;", copy.getScripterDeclarations());
        assertEquals("helper.java", copy.getScripterExtraFiles());
        assertEquals("<fileManager/>", copy.getFileManagerBlock());

        // Mutate every mutable structure on copy
        copy.getDataContainerSignals()[0] = "MUTATED";
        copy.getOptimizerParameters().put("R1", 999.0);
        copy.getOptimizerNames().add("X");
        copy.getOptimizerValues().add(999.0);
        copy.getExtraTokens().put("customKey", "MUTATED");
        copy.getGraphRegisters().clear();

        CircuitModel.ComponentData copyR1 = copy.getCircuitComponents().get(0);
        copyR1.setName("R1_MUT");
        copyR1.setParameter("resistance", 555.0);
        copyR1.getRawParameters()[1] = 888.0;
        copyR1.getParameterStrings()[0] = "999";
        copyR1.getNameOpt()[0] = "MUT";
        copyR1.getTerminalXLabels()[0] = "MUT_X";
        copyR1.getTerminalYLabels()[0] = "MUT_Y";
        copyR1.getRawTerminalXLabels()[0] = "MUT_RX";
        copyR1.getRawTerminalYLabels()[0] = "MUT_RY";
        copyR1.getPosition()[0] = 999;
        copyR1.getExtraLines().add("extra 2");
        ((double[]) copyR1.getParameters().get("nestedArray"))[0] = -1.0;
        List<?> origList = assertInstanceOf(List.class, template.getCircuitComponents().get(0).getParameters().get("nestedList"));
        List<?> copyList = assertInstanceOf(List.class, copyR1.getParameters().get("nestedList"));
        assertNotSame(origList, copyList);
        Map<?, ?> origMap = assertInstanceOf(Map.class, template.getCircuitComponents().get(0).getParameters().get("nestedMap"));
        Map<?, ?> copyMap = assertInstanceOf(Map.class, copyR1.getParameters().get("nestedMap"));
        assertNotSame(origMap, copyMap);
        List<Object> copiedList = new java.util.ArrayList<>(copyList);
        copiedList.add("c");
        copyR1.getParameters().put("nestedList", copiedList);
        Map<Object, Object> copiedMap = new java.util.LinkedHashMap<>(copyMap);
        copiedMap.put("k", 99);
        copyR1.getParameters().put("nestedMap", copiedMap);

        copy.getControlComponents().clear();
        copy.getThermalComponents().clear();
        copy.getSpecialComponents().clear();
        copy.getConnections().get(0).getPoints()[0][0] = 777;
        copy.getConnections().get(0).setLabel("MUT_NET");

        // Template must be completely untouched
        assertEquals("u_out", template.getDataContainerSignals()[0]);
        assertEquals(10.0, template.getOptimizerParameters().get("R1"));
        assertEquals(List.of("R1"), template.getOptimizerNames());
        assertEquals(List.of(10.0), template.getOptimizerValues());
        assertEquals("customVal", template.getExtraTokens().get("customKey"));
        assertEquals(1, template.getGraphRegisters().size());
        assertEquals(1, template.getControlComponents().size());
        assertEquals(1, template.getThermalComponents().size());
        assertEquals(1, template.getSpecialComponents().size());

        CircuitModel.ComponentData origR1 = template.getCircuitComponents().get(0);
        assertEquals("R1", origR1.getName());
        assertEquals(10.0, origR1.getRawParameters()[0]);
        assertEquals(20.0, origR1.getRawParameters()[1]);
        assertEquals("10", origR1.getParameterStrings()[0]);
        assertEquals("optA", origR1.getNameOpt()[0]);
        assertEquals("n1", origR1.getTerminalXLabels()[0]);
        assertEquals("n2", origR1.getTerminalYLabels()[0]);
        assertEquals("rn1", origR1.getRawTerminalXLabels()[0]);
        assertEquals("rn2", origR1.getRawTerminalYLabels()[0]);
        assertEquals(10, origR1.getPosition()[0]);
        assertEquals(1, origR1.getExtraLines().size());
        assertEquals(1.0, ((double[]) origR1.getParameters().get("nestedArray"))[0]);
        assertEquals(List.of("a", "b"), origR1.getParameters().get("nestedList"));
        assertEquals(7, assertInstanceOf(Map.class, origR1.getParameters().get("nestedMap")).get("k"));

        assertEquals(10, template.getConnections().get(0).getPoints()[0][0]);
        assertEquals("netA", template.getConnections().get(0).getLabel());
    }

    @Test
    void concurrentDeepCopiesHaveZeroCrossThreadContamination() throws Exception {
        CircuitModel template = buildPopulatedModel();
        int tasks = 32;
        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Double>> futures = new ArrayList<>(tasks);
            for (int i = 0; i < tasks; i++) {
                final double resistance = 1.0 + i * 10.0;
                futures.add(exec.submit(() -> {
                    CircuitModel copy = template.deepCopy();
                    CircuitModel.ComponentData r = copy.getCircuitComponents().get(0);
                    r.setParameter("resistance", resistance);
                    Thread.yield();
                    return r.getRawParameters()[0];
                }));
            }
            for (int i = 0; i < tasks; i++) {
                assertEquals(1.0 + i * 10.0, futures.get(i).get(), 0.0);
            }
        }
        assertEquals(10.0, template.getCircuitComponents().get(0).getRawParameters()[0], 0.0);
    }
}
