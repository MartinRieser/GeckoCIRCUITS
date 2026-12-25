package gecko.rest.service;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitFileWriter;
import gecko.core.io.CircuitModel;
import gecko.rest.model.circuit.ComponentPatchRequest;
import gecko.rest.model.circuit.EditorModelResponse;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SignalPortalEditTest {

    @Test
    void loadsPatchesAndRoundTripsGotoFromSignalTag() throws Exception {
        String ipes = """
                verbindungLeistungskreisANZAHL 0
                verbindungControlANZAHL 2
                verbindungCONTROL (0)
                <Verbindung>
                label /theta_est
                x[] 6 8
                y[] 10 10
                enabledShorted 1
                connectorType 2
                <\\Verbindung>
                verbindungCONTROL (1)
                <Verbindung>
                label theta_est
                x[] 50 52
                y[] 50 50
                enabledShorted 1
                connectorType 2
                <\\Verbindung>
                elementANZAHL 0
                controlANZAHL 3
                c (0)
                <ElementCONTROL>
                labelAnfangsKnoten[] /theta_est
                labelEndKnoten[]
                enabledShorted 1
                typ 1066
                uniqueObjectIdentifier 2001
                x 10
                y 10
                parameter[] 0.0
                parameterString[] /theta_est/NIX_NIX_NIX/0
                nameOpt[] null
                orientierung 503
                idStringDialog GO_TH
                <\\ElementCONTROL>
                c (1)
                <ElementCONTROL>
                labelAnfangsKnoten[]
                labelEndKnoten[] /theta_est
                enabledShorted 1
                typ 1067
                uniqueObjectIdentifier 2002
                x 20
                y 10
                parameter[] 0.0
                parameterString[] /theta_est/NIX_NIX_NIX/0
                nameOpt[] null
                orientierung 503
                idStringDialog FR_TH
                <\\ElementCONTROL>
                c (2)
                <ElementCONTROL>
                labelAnfangsKnoten[]
                labelEndKnoten[]
                enabledShorted 1
                typ 1001
                uniqueObjectIdentifier 2003
                x 30
                y 10
                parameter[] 2.0
                parameterString[] NIX_NIX_NIX
                nameOpt[] null
                orientierung 503
                idStringDialog GAIN_1
                <\\ElementCONTROL>
                tDURATION 0.01
                dt 1e-5
                solverType 0
                FileVersion 1
                """;

        CircuitFileService fileService = new CircuitFileService();
        CircuitEditService service = new CircuitEditService(fileService);
        String b64 = Base64.getEncoder().encodeToString(ipes.getBytes(StandardCharsets.UTF_8));
        String cid = fileService.loadCircuit(b64, "portal.ipes").circuitId();

        EditorModelResponse loaded = service.getEditorModel(cid);
        EditorModelResponse.Component go = loaded.components().stream()
                .filter(c -> "GO_TH".equals(c.name())).findFirst().orElseThrow();
        assertEquals("theta_est", go.parameters().get("signalTag"));
        assertFalse(go.parameters().containsKey("coupledComponent"));

        service.patchComponent(cid, "GO_TH",
                new ComponentPatchRequest(null, null, null, null, Map.of("signalTag", "/omega_est")));
        service.patchComponent(cid, "FR_TH",
                new ComponentPatchRequest(null, null, null, null, Map.of("signalTag", "omega_est")));

        EditorModelResponse updated = service.getEditorModel(cid);
        EditorModelResponse.Component goAfter = updated.components().stream()
                .filter(c -> "GO_TH".equals(c.name())).findFirst().orElseThrow();
        EditorModelResponse.Component frAfter = updated.components().stream()
                .filter(c -> "FR_TH".equals(c.name())).findFirst().orElseThrow();
        assertEquals("omega_est", goAfter.parameters().get("signalTag"));
        assertEquals("omega_est", frAfter.parameters().get("signalTag"));

        CircuitModel model = fileService.getModel(cid);
        String saved = CircuitFileWriter.writeToString(model);
        CircuitModel reparsed = new CircuitFileParser().parse(new BufferedReader(new StringReader(saved)), "portal.ipes");
        CircuitModel.ComponentData reparsedGo = reparsed.getControlComponents().stream()
                .filter(c -> "GO_TH".equals(c.getName())).findFirst().orElseThrow();
        CircuitModel.ComponentData reparsedFr = reparsed.getControlComponents().stream()
                .filter(c -> "FR_TH".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("omega_est", reparsedGo.getParameterStrings()[0]);
        assertEquals("omega_est", reparsedGo.getRawTerminalXLabels()[0]);
        assertEquals("omega_est", reparsedFr.getRawTerminalYLabels()[0]);

        CircuitModel.ConnectionData portalWire = reparsed.getConnections().stream()
                .filter(w -> w.getPoints() != null && w.getPoints().length > 0 && w.getPoints()[0][0] == 6)
                .findFirst().orElseThrow();
        assertEquals("omega_est", portalWire.getLabel());

        CircuitModel.ConnectionData unrelatedWire = reparsed.getConnections().stream()
                .filter(w -> w.getPoints() != null && w.getPoints().length > 0 && w.getPoints()[0][0] == 50)
                .findFirst().orElseThrow();
        assertEquals("theta_est", unrelatedWire.getLabel());

        // Editing a FROM tag is a single-flag re-bind, not a rename of the GOTO net.
        service.patchComponent(cid, "FR_TH",
                new ComponentPatchRequest(null, null, null, null, Map.of("signalTag", "rebind_sig")));
        EditorModelResponse rebound = service.getEditorModel(cid);
        EditorModelResponse.Component goRebound = rebound.components().stream()
                .filter(c -> "GO_TH".equals(c.name())).findFirst().orElseThrow();
        EditorModelResponse.Component frRebound = rebound.components().stream()
                .filter(c -> "FR_TH".equals(c.name())).findFirst().orElseThrow();
        assertEquals("omega_est", goRebound.parameters().get("signalTag"));
        assertEquals("rebind_sig", frRebound.parameters().get("signalTag"));

        // Non-portal CONTROL blocks must reject signalTag patches with 400.
        assertThrows(ResponseStatusException.class, () -> service.patchComponent(cid, "GAIN_1",
                new ComponentPatchRequest(null, null, null, null, Map.of("signalTag", "nope"))));
    }

    @Test
    void patchesAndRoundTripsMotorInverterEncoderAndNativeCNamedParams() throws Exception {
        String ipes = """
                verbindungLeistungskreisANZAHL 0
                verbindungControlANZAHL 0
                elementANZAHL 2
                controlANZAHL 2
                e (0)
                <ElementLK>
                labelAnfangsKnoten[] /uA /uB /uC
                labelEndKnoten[]
                enabledShorted 1
                typ 15
                uniqueObjectIdentifier 3001
                x 20
                y 10
                parameter[] 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.045
                parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
                nameOpt[] null
                orientierung 503
                idStringDialog M1
                <\\ElementLK>
                e (1)
                <ElementLK>
                labelAnfangsKnoten[] /dc_p /0
                labelEndKnoten[] /U /V /W
                enabledShorted 1
                typ 54
                uniqueObjectIdentifier 3002
                x 30
                y 10
                parameter[] 0.01 0.0 10000.0
                parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
                nameOpt[] null
                orientierung 503
                idStringDialog INV1
                <\\ElementLK>
                c (0)
                <ElementCONTROL>
                labelAnfangsKnoten[]
                labelEndKnoten[] /th
                enabledShorted 1
                typ 1061
                uniqueObjectIdentifier 3003
                x 10
                y 20
                parameter[] 0.0 1024.0 4.0 2.0 0.0 0.0 2.0 14.0 0.0 0.0 0.0 0.0
                parameterString[] /M1/NIX_NIX_NIX/0
                nameOpt[] null
                orientierung 503
                idStringDialog ENC1
                <\\ElementCONTROL>
                c (1)
                <ElementCONTROL>
                labelAnfangsKnoten[] /in
                labelEndKnoten[] /out
                enabledShorted 1
                typ 88
                uniqueObjectIdentifier 3004
                x 10
                y 30
                parameter[] 0.0 0.0 0.0 0.0 0.0 1.0 0.0 0.0 0.0 1.0
                parameterString[]
                nameOpt[] null
                orientierung 503
                idStringDialog NATIVE1
                libraryPath dummy.dll
                <\\ElementCONTROL>
                tDURATION 0.01
                dt 1e-5
                solverType 0
                FileVersion 1
                """;
        CircuitFileService fileService = new CircuitFileService();
        CircuitEditService service = new CircuitEditService(fileService);
        String b64 = Base64.getEncoder().encodeToString(ipes.getBytes(StandardCharsets.UTF_8));
        String cid = fileService.loadCircuit(b64, "named.ipes").circuitId();

        String csv = "id,iq,psi_d,psi_q\n0,0,0,0\n0,10,0,0.04\n10,0,0.02,0\n10,10,0.02,0.04";
        service.patchComponent(cid, "M1", new ComponentPatchRequest(null, null, null, null,
                Map.of("extTorqueSignal", "/T_ext", "extLockSignal", "lock_ext", "lutCsv", csv)));
        service.patchComponent(cid, "INV1", new ComponentPatchRequest(null, null, null, null,
                Map.of("dutySignalU", "d_u", "dutySignalV", "d_v", "dutySignalW", "d_w", "enableSignal", "en")));
        service.patchComponent(cid, "ENC1", new ComponentPatchRequest(null, null, null, null,
                Map.of("machineName", "M1")));
        service.patchComponent(cid, "NATIVE1", new ComponentPatchRequest(null, null, null, null,
                Map.of("execMode", 1, "ctrlFreqHz", 5000.0, "pipelineDelaySteps", 2, "slowTaskMode", 2, "slowDividerM", 10)));

        EditorModelResponse updated = service.getEditorModel(cid);
        EditorModelResponse.Component motorDto = updated.components().stream()
                .filter(c -> "M1".equals(c.name())).findFirst().orElseThrow();
        assertEquals("T_ext", motorDto.parameters().get("extTorqueSignal"));
        assertEquals("lock_ext", motorDto.parameters().get("extLockSignal"));
        assertEquals(csv, motorDto.parameters().get("lutCsv"));
        EditorModelResponse.Component invDto = updated.components().stream()
                .filter(c -> "INV1".equals(c.name())).findFirst().orElseThrow();
        assertEquals("d_u", invDto.parameters().get("dutySignalU"));
        assertEquals("en", invDto.parameters().get("enableSignal"));
        EditorModelResponse.Component encDto = updated.components().stream()
                .filter(c -> "ENC1".equals(c.name())).findFirst().orElseThrow();
        assertEquals("M1", encDto.parameters().get("machineName"));
        EditorModelResponse.Component nativeDto = updated.components().stream()
                .filter(c -> "NATIVE1".equals(c.name())).findFirst().orElseThrow();
        assertEquals(1.0, ((Number) nativeDto.parameters().get("execMode")).doubleValue(), 1e-12);
        assertEquals(5000.0, ((Number) nativeDto.parameters().get("ctrlFreqHz")).doubleValue(), 1e-12);

        CircuitModel model = fileService.getModel(cid);
        String saved = CircuitFileWriter.writeToString(model);
        CircuitModel reparsed = new CircuitFileParser().parse(new BufferedReader(new StringReader(saved)), "named.ipes");
        CircuitModel.ComponentData motor = reparsed.getCircuitComponents().stream()
                .filter(c -> "M1".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("T_ext", motor.getParameterStrings()[0]);
        assertEquals("lock_ext", motor.getParameterStrings()[1]);
        assertEquals(csv, motor.getParameters().get("lutCsv"));
        CircuitModel.ComponentData nativeC = reparsed.getControlComponents().stream()
                .filter(c -> "NATIVE1".equals(c.getName())).findFirst().orElseThrow();
        assertEquals(1.0, nativeC.getRawParameters()[3], 1e-12);
        assertEquals(5000.0, nativeC.getRawParameters()[4], 1e-12);
        assertEquals(2.0, nativeC.getRawParameters()[6], 1e-12);
        assertEquals(10.0, nativeC.getRawParameters()[9], 1e-12);

        assertThrows(ResponseStatusException.class, () -> service.patchComponent(cid, "M1",
                new ComponentPatchRequest(null, null, null, null, Map.of("bogusKey", "x"))));
        assertThrows(ResponseStatusException.class, () -> service.patchComponent(cid, "NATIVE1",
                new ComponentPatchRequest(null, null, null, null, Map.of("execMode", "10kHz"))));

        // Clearing lutCsv also clears legacy parameterStrings[2].
        service.patchComponent(cid, "M1", new ComponentPatchRequest(null, null, null, null,
                Map.of("lutCsv", "")));
        CircuitModel cleared = fileService.getModel(cid);
        CircuitModel.ComponentData motorCleared = cleared.getCircuitComponents().stream()
                .filter(c -> "M1".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("", motorCleared.getParameterStrings()[2]);
        String clearedSaved = CircuitFileWriter.writeToString(cleared);
        CircuitModel clearedParsed = new CircuitFileParser().parse(
                new BufferedReader(new StringReader(clearedSaved)), "named.ipes");
        CircuitModel.ComponentData motorParsed = clearedParsed.getCircuitComponents().stream()
                .filter(c -> "M1".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("", motorParsed.getParameterStrings()[2]);
    }
}
