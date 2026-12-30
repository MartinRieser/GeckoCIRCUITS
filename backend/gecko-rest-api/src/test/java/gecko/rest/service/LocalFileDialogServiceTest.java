package gecko.rest.service;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalFileDialogServiceTest {

    @Test
    void openCircuitReturnsPickedPayloadAndCancelledResult(@TempDir Path tempDir) throws Exception {
        Path circuit = tempDir.resolve("demo.ipes");
        byte[] content = "GeckoSimulationProject".getBytes(StandardCharsets.UTF_8);
        Files.write(circuit, content);

        LocalFileDialogService pickedSvc = new LocalFileDialogService(true, req -> {
            assertEquals("open", req.mode());
            assertEquals(tempDir.toAbsolutePath().normalize().toString(), req.initialDir());
            return circuit.toString();
        });
        LocalFileDialogService.OpenFileResult picked = pickedSvc.openCircuit(tempDir.resolve("prev.ipes").toString());
        assertEquals("picked", picked.status());
        assertEquals("demo.ipes", picked.name());
        assertEquals(circuit.toAbsolutePath().normalize().toString(), picked.path());
        assertArrayEquals(content, Base64.getDecoder().decode(picked.base64()));

        LocalFileDialogService cancelSvc = new LocalFileDialogService(true, req -> null);
        LocalFileDialogService.OpenFileResult cancelled = cancelSvc.openCircuit(null);
        assertEquals("cancelled", cancelled.status());
        assertNull(cancelled.path());
    }

    @Test
    void openCircuitRejectsDisallowedExtension(@TempDir Path tempDir) throws Exception {
        Path exe = tempDir.resolve("bad.exe");
        Files.write(exe, new byte[]{1, 2, 3});
        LocalFileDialogService svc = new LocalFileDialogService(true, req -> exe.toString());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> svc.openCircuit(null));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void openNativeLibraryAcceptsDllAndRejectsExe(@TempDir Path tempDir) throws Exception {
        Path dll = tempDir.resolve("ctrl.dll");
        byte[] bytes = new byte[]{'M', 'Z', 0x01, 0x02};
        Files.write(dll, bytes);

        LocalFileDialogService okSvc = new LocalFileDialogService(true, req -> dll.toString());
        LocalFileDialogService.OpenFileResult res = okSvc.openNativeLibrary(tempDir.resolve("c.ipes").toString());
        assertEquals("picked", res.status());
        assertEquals("ctrl.dll", res.name());
        assertEquals(dll.toAbsolutePath().normalize().toString(), res.path());
        assertArrayEquals(bytes, Base64.getDecoder().decode(res.base64()));

        Path exe = tempDir.resolve("notlib.exe");
        Files.write(exe, bytes);
        LocalFileDialogService badSvc = new LocalFileDialogService(true, req -> exe.toString());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> badSvc.openNativeLibrary(null));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void saveCircuitWritesFileAndAppendsExtensionAndHandlesCancel(@TempDir Path tempDir) throws Exception {
        byte[] data = "SAVED_IPES".getBytes(StandardCharsets.UTF_8);
        String b64 = Base64.getEncoder().encodeToString(data);
        Path targetNoExt = tempDir.resolve("my_circuit");

        LocalFileDialogService svc = new LocalFileDialogService(true, req -> {
            assertEquals("save", req.mode());
            assertEquals("suggested.ipes", req.fileName());
            return targetNoExt.toString();
        });
        LocalFileDialogService.SaveFileResult res = svc.saveCircuit(b64, "suggested", tempDir.resolve("old.ipes").toString());
        assertEquals("saved", res.status());
        Path expected = tempDir.resolve("my_circuit.ipes").toAbsolutePath().normalize();
        assertEquals(expected.toString(), res.path());
        assertArrayEquals(data, Files.readAllBytes(expected));

        LocalFileDialogService cancelSvc = new LocalFileDialogService(true, req -> "  ");
        assertEquals("cancelled", cancelSvc.saveCircuit(b64, "x.ipes", null).status());
    }

    @Test
    void saveCircuitCoercesNonCircuitAndTrailingDotExtensionsToIpes(@TempDir Path tempDir) throws Exception {
        byte[] data = "DATA".getBytes(StandardCharsets.UTF_8);
        String b64 = Base64.getEncoder().encodeToString(data);

        LocalFileDialogService jsonSvc = new LocalFileDialogService(true, req -> tempDir.resolve("notes.json").toString());
        LocalFileDialogService.SaveFileResult jsonRes = jsonSvc.saveCircuit(b64, "notes", null);
        Path expectedJson = tempDir.resolve("notes.json.ipes").toAbsolutePath().normalize();
        assertEquals(expectedJson.toString(), jsonRes.path());
        assertArrayEquals(data, Files.readAllBytes(expectedJson));

        LocalFileDialogService noExtSvc = new LocalFileDialogService(true, req -> tempDir.resolve("my_circuit").toString());
        LocalFileDialogService.SaveFileResult noExtRes = noExtSvc.saveCircuit(b64, "my_circuit", null);
        Path expectedNoExt = tempDir.resolve("my_circuit.ipes").toAbsolutePath().normalize();
        assertEquals(expectedNoExt.toString(), noExtRes.path());
        assertArrayEquals(data, Files.readAllBytes(expectedNoExt));

        LocalFileDialogService dotSvc = new LocalFileDialogService(true, req -> tempDir.resolve("my_circuit.").toString());
        LocalFileDialogService.SaveFileResult dotRes = dotSvc.saveCircuit(b64, "my_circuit", null);
        assertEquals(expectedNoExt.toString(), dotRes.path());

        LocalFileDialogService txtSvc = new LocalFileDialogService(true, req -> tempDir.resolve("my_circuit.txt").toString());
        LocalFileDialogService.SaveFileResult txtRes = txtSvc.saveCircuit(b64, "my_circuit", null);
        Path expectedTxt = tempDir.resolve("my_circuit.txt").toAbsolutePath().normalize();
        assertEquals(expectedTxt.toString(), txtRes.path());
        assertArrayEquals(data, Files.readAllBytes(expectedTxt));
    }

    @Test
    void saveFileDirectSupportsHeadersAndRejectsUnsafeInputs(@TempDir Path tempDir) throws Exception {
        Path nestedHeader = tempDir.resolve("generated").resolve("ctrl_mcu_gecko.hpp");
        String b64 = Base64.getEncoder().encodeToString("#pragma once\n".getBytes(StandardCharsets.UTF_8));
        LocalFileDialogService svc = new LocalFileDialogService(true, req -> null);

        // Before any directory is approved, direct save is forbidden.
        ResponseStatusException unapproved = assertThrows(ResponseStatusException.class,
                () -> svc.saveFileDirect(nestedHeader.toString(), b64));
        assertEquals(HttpStatus.FORBIDDEN, unapproved.getStatusCode());

        // Approving tempDir allows writes inside tempDir and its subdirectories.
        svc.approveDirectory(tempDir);
        svc.saveFileDirect(nestedHeader.toString(), b64);
        assertTrue(Files.isRegularFile(nestedHeader));
        assertEquals("#pragma once\n", Files.readString(nestedHeader, StandardCharsets.UTF_8));

        // Sibling directory with same string prefix must still be rejected.
        Path siblingDir = tempDir.resolveSibling(tempDir.getFileName().toString() + "_other");
        Path outside = siblingDir.resolve("escape.hpp");
        ResponseStatusException outsideEx = assertThrows(ResponseStatusException.class,
                () -> svc.saveFileDirect(outside.toString(), b64));
        assertEquals(HttpStatus.FORBIDDEN, outsideEx.getStatusCode());

        ResponseStatusException badExt = assertThrows(ResponseStatusException.class,
                () -> svc.saveFileDirect(tempDir.resolve("evil.exe").toString(), b64));
        assertEquals(HttpStatus.BAD_REQUEST, badExt.getStatusCode());

        ResponseStatusException bareName = assertThrows(ResponseStatusException.class,
                () -> svc.saveFileDirect("bare.ipes", b64));
        assertEquals(HttpStatus.BAD_REQUEST, bareName.getStatusCode());
    }

    @Test
    void openSaveAndReadApproveParentDirectoryForDirectSave(@TempDir Path tempDir) throws Exception {
        String b64 = Base64.getEncoder().encodeToString("OK".getBytes(StandardCharsets.UTF_8));

        Path openDir = Files.createDirectories(tempDir.resolve("opened"));
        Path openFile = openDir.resolve("c.ipes");
        Files.writeString(openFile, "C", StandardCharsets.UTF_8);
        LocalFileDialogService openSvc = new LocalFileDialogService(true, req -> openFile.toString());
        openSvc.openCircuit(null);
        openSvc.saveFileDirect(openDir.resolve("generated/a.hpp").toString(), b64);
        assertTrue(Files.isRegularFile(openDir.resolve("generated/a.hpp")));

        Path saveDir = Files.createDirectories(tempDir.resolve("saved"));
        Path saveFile = saveDir.resolve("s.ipes");
        LocalFileDialogService saveSvc = new LocalFileDialogService(true, req -> saveFile.toString());
        saveSvc.saveCircuit(b64, "s.ipes", null);
        saveSvc.saveFileDirect(saveDir.resolve("b.c").toString(), b64);
        assertTrue(Files.isRegularFile(saveDir.resolve("b.c")));

        Path readDir = Files.createDirectories(tempDir.resolve("read"));
        Path readFile = readDir.resolve("r.ipes");
        Files.writeString(readFile, "R", StandardCharsets.UTF_8);
        LocalFileDialogService readSvc = new LocalFileDialogService(true, req -> null);
        readSvc.readIpesFile(readFile.toString());
        readSvc.saveFileDirect(readDir.resolve("sub/d.h").toString(), b64);
        assertTrue(Files.isRegularFile(readDir.resolve("sub/d.h")));
    }

    @Test
    void disabledServiceRejectsAllOperationsWith501(@TempDir Path tempDir) {
        LocalFileDialogService disabled = new LocalFileDialogService(false, req -> null);
        String b64 = Base64.getEncoder().encodeToString("X".getBytes(StandardCharsets.UTF_8));
        assertFalse(disabled.isAvailable());

        assertEquals(HttpStatus.NOT_IMPLEMENTED,
                assertThrows(ResponseStatusException.class, () -> disabled.openCircuit(null)).getStatusCode());
        assertEquals(HttpStatus.NOT_IMPLEMENTED,
                assertThrows(ResponseStatusException.class, () -> disabled.openNativeLibrary(null)).getStatusCode());
        assertEquals(HttpStatus.NOT_IMPLEMENTED,
                assertThrows(ResponseStatusException.class, () -> disabled.saveCircuit(b64, "a.ipes", null)).getStatusCode());
        assertEquals(HttpStatus.NOT_IMPLEMENTED,
                assertThrows(ResponseStatusException.class,
                        () -> disabled.saveFileDirect(tempDir.resolve("a.ipes").toString(), b64)).getStatusCode());
        assertEquals(HttpStatus.NOT_IMPLEMENTED,
                assertThrows(ResponseStatusException.class,
                        () -> disabled.readIpesFile(tempDir.resolve("a.ipes").toString())).getStatusCode());
    }

    @Test
    void sanitizeSuggestedFilenameHandlesEdgeCases() {
        assertEquals("circuit.ipes", LocalFileDialogService.sanitizeSuggestedFilename(null));
        assertEquals("circuit.ipes", LocalFileDialogService.sanitizeSuggestedFilename("   "));
        assertEquals("circuit.ipes", LocalFileDialogService.sanitizeSuggestedFilename("..."));
        assertEquals("circuit.ipes", LocalFileDialogService.sanitizeSuggestedFilename("dir/"));
        assertEquals("name.ipes", LocalFileDialogService.sanitizeSuggestedFilename("name."));
        assertEquals("name.ipes", LocalFileDialogService.sanitizeSuggestedFilename("name. . "));
        assertEquals("a_b_c_d_e_f_.ipes",
                LocalFileDialogService.sanitizeSuggestedFilename("dir/a<b>c:d\"e|f?.ipes"));
        assertEquals("my_file.ipes", LocalFileDialogService.sanitizeSuggestedFilename("my*file"));
    }

    @Test
    void dialogTimeoutMapsToGatewayTimeout() {
        LocalFileDialogService svc = new LocalFileDialogService(true, req -> {
            throw new LocalFileDialogService.DialogTimeoutException("timed out");
        });
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> svc.openCircuit(null));
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, ex.getStatusCode());
    }

    @Test
    void runProcessWithTimeoutDestroysHungProcess() {
        boolean isWin = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        ProcessBuilder pb = isWin
                ? new ProcessBuilder("cmd.exe", "/c", "ping -n 30 127.0.0.1 >nul")
                : new ProcessBuilder("sh", "-c", "sleep 30");

        long start = System.nanoTime();
        assertThrows(LocalFileDialogService.DialogTimeoutException.class,
                () -> LocalFileDialogService.runProcessWithTimeout(pb, 200L));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertTrue(elapsedMs < 5_000L, "Expected timeout cleanup within 5s, took " + elapsedMs + "ms");
    }

    @Test
    void buildOsDialogCommandForMacUsesActivateAndAsAliasWithoutOfType() throws Exception {
        LocalFileDialogService.DialogRequest openReq = new LocalFileDialogService.DialogRequest(
                "open", "Open", "", "/Users/dev/proj", null, List.of("ipes", "txt"));
        LocalFileDialogService.DialogCommand openCmd = LocalFileDialogService.buildOsDialogCommand(
                openReq, "Mac OS X", exe -> "osascript".equals(exe) ? "/usr/bin/osascript" : null);
        assertFalse(openCmd.exitCodeOneIsCancel());
        List<String> openArgs = openCmd.processBuilder().command();
        assertEquals("/usr/bin/osascript", openArgs.get(0));
        assertEquals("-e", openArgs.get(1));
        String openScript = openArgs.get(2);
        assertTrue(openScript.startsWith("activate\n"));
        assertTrue(openScript.contains("(POSIX file d) as alias"));
        assertFalse(openScript.contains("of type"));

        LocalFileDialogService.DialogRequest saveReq = new LocalFileDialogService.DialogRequest(
                "save", "Save", "", "/Users/dev/proj", "demo.ipes", List.of("ipes"));
        LocalFileDialogService.DialogCommand saveCmd = LocalFileDialogService.buildOsDialogCommand(
                saveReq, "Mac OS X", exe -> "osascript".equals(exe) ? "/usr/bin/osascript" : null);
        assertFalse(saveCmd.exitCodeOneIsCancel());
        String saveScript = saveCmd.processBuilder().command().get(2);
        assertTrue(saveScript.startsWith("activate\n"));
        assertTrue(saveScript.contains("(POSIX file d) as alias"));
        assertTrue(saveScript.contains("choose file name"));
    }

    @Test
    void buildOsDialogCommandForLinuxZenityAppendsTrailingSlashAndFilters() throws Exception {
        LocalFileDialogService.DialogRequest openReq = new LocalFileDialogService.DialogRequest(
                "open", "Open", "", "/home/dev/proj", null, List.of("ipes", "txt"));
        LocalFileDialogService.DialogCommand cmd = LocalFileDialogService.buildOsDialogCommand(
                openReq, "Linux", exe -> "zenity".equals(exe) ? "/usr/bin/zenity" : null);
        assertTrue(cmd.exitCodeOneIsCancel());
        List<String> args = cmd.processBuilder().command();
        assertEquals("/usr/bin/zenity", args.get(0));
        assertTrue(args.contains("--filename=/home/dev/proj/"));
        assertTrue(args.stream().anyMatch(a -> a.startsWith("--file-filter=") && a.contains("*.ipes") && a.contains("*.txt")));

        LocalFileDialogService.DialogRequest saveReq = new LocalFileDialogService.DialogRequest(
                "save", "Save", "", "/home/dev/proj", "out.ipes", List.of("ipes"));
        LocalFileDialogService.DialogCommand saveCmd = LocalFileDialogService.buildOsDialogCommand(
                saveReq, "Linux", exe -> "zenity".equals(exe) ? "/usr/bin/zenity" : null);
        assertTrue(saveCmd.processBuilder().command().contains("--filename=/home/dev/proj/out.ipes"));
        assertTrue(saveCmd.processBuilder().command().contains("--save"));
    }

    @Test
    void buildOsDialogCommandForLinuxKdialogFormatsPathsAndFilters() throws Exception {
        LocalFileDialogService.DialogRequest openReq = new LocalFileDialogService.DialogRequest(
                "open", "Open", "", "/home/dev/proj", null, List.of("ipes", "txt"));
        LocalFileDialogService.DialogCommand openCmd = LocalFileDialogService.buildOsDialogCommand(
                openReq, "Linux", exe -> "kdialog".equals(exe) ? "/usr/bin/kdialog" : null);
        assertTrue(openCmd.exitCodeOneIsCancel());
        List<String> openArgs = openCmd.processBuilder().command();
        assertEquals("/usr/bin/kdialog", openArgs.get(0));
        assertEquals("--getopenfilename", openArgs.get(1));
        assertEquals("/home/dev/proj/", openArgs.get(2));
        assertEquals("*.ipes *.txt|Supported files\n*|All files", openArgs.get(3));

        LocalFileDialogService.DialogRequest saveReq = new LocalFileDialogService.DialogRequest(
                "save", "Save", "", "/home/dev/proj", "name.ipes", List.of("ipes"));
        LocalFileDialogService.DialogCommand saveCmd = LocalFileDialogService.buildOsDialogCommand(
                saveReq, "Linux", exe -> "kdialog".equals(exe) ? "/usr/bin/kdialog" : null);
        List<String> saveArgs = saveCmd.processBuilder().command();
        assertEquals("--getsavefilename", saveArgs.get(1));
        assertEquals("/home/dev/proj/name.ipes", saveArgs.get(2));
        assertEquals("*.ipes|Supported files\n*|All files", saveArgs.get(3));
    }

    @Test
    void linuxIsAvailableRequiresDisplayOrWaylandAndDialogBinary() {
        var hasZenity = (java.util.function.Function<String, String>)
                exe -> "zenity".equals(exe) ? "/usr/bin/zenity" : null;

        LocalFileDialogService headless = new LocalFileDialogService(
                true, req -> null, 1000L, "Linux", key -> null, hasZenity);
        assertFalse(headless.isAvailable());

        Map<String, String> x11Env = Map.of("DISPLAY", ":0");
        LocalFileDialogService x11 = new LocalFileDialogService(
                true, req -> null, 1000L, "Linux", x11Env::get, hasZenity);
        assertTrue(x11.isAvailable());

        Map<String, String> waylandEnv = Map.of("WAYLAND_DISPLAY", "wayland-0");
        LocalFileDialogService wayland = new LocalFileDialogService(
                true, req -> null, 1000L, "Linux", waylandEnv::get, hasZenity);
        assertTrue(wayland.isAvailable());

        LocalFileDialogService noTool = new LocalFileDialogService(
                true, req -> null, 1000L, "Linux", x11Env::get, exe -> null);
        assertFalse(noTool.isAvailable());
    }

    @Test
    void windowsIsAvailableChecksPowershellExecutable() {
        LocalFileDialogService missingPs = new LocalFileDialogService(
                true, req -> null, 1000L, "Windows 11", key -> null, exe -> null);
        assertFalse(missingPs.isAvailable());

        LocalFileDialogService presentPs = new LocalFileDialogService(
                true, req -> null, 1000L, "Windows 11", key -> null,
                exe -> "powershell.exe".equalsIgnoreCase(exe)
                        ? "C:\\Windows\\System32\\WindowsPowerShell\\v1.0\\powershell.exe"
                        : null);
        assertTrue(presentPs.isAvailable());
    }

    @Test
    void runProcessWithTimeoutHandlesExitCodeOneCancelVsError() throws Exception {
        boolean isWin = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        ProcessBuilder exit1Cancel = isWin
                ? new ProcessBuilder("cmd.exe", "/c", "exit /b 1")
                : new ProcessBuilder("sh", "-c", "exit 1");
        assertNull(LocalFileDialogService.runProcessWithTimeout(
                new LocalFileDialogService.DialogCommand(exit1Cancel, true), 5_000L));

        ProcessBuilder exit1Error = isWin
                ? new ProcessBuilder("cmd.exe", "/c", "echo boom 1>&2 & exit /b 1")
                : new ProcessBuilder("sh", "-c", "echo boom >&2; exit 1");
        IOException ex = assertThrows(IOException.class,
                () -> LocalFileDialogService.runProcessWithTimeout(
                        new LocalFileDialogService.DialogCommand(exit1Error, false), 5_000L));
        assertTrue(ex.getMessage().contains("code 1"));
        assertTrue(ex.getMessage().contains("boom"));
    }

    @Test
    void stripTrailingNewlinesPreservesLeadingAndTrailingSpaces() {
        assertEquals("  my circuit.ipes  ",
                LocalFileDialogService.stripTrailingNewlines("  my circuit.ipes  \r\n"));
        assertEquals("demo.ipes", LocalFileDialogService.stripTrailingNewlines("demo.ipes\n"));
        assertEquals("", LocalFileDialogService.stripTrailingNewlines("\r\n\n"));
    }

    @Test
    void canonicalizePathResolvesNestedNonExistentSubdirs(@TempDir Path tempDir) throws Exception {
        Path realTemp = tempDir.toRealPath();
        Path nested = tempDir.resolve("generated").resolve("sub").resolve("ctrl_mcu_gecko.hpp");
        assertEquals(
                realTemp.resolve("generated").resolve("sub").resolve("ctrl_mcu_gecko.hpp"),
                LocalFileDialogService.canonicalizePath(nested));
    }

    @Test
    void danglingSymlinkAndDirectSymlinkTargetAreRejectedWith403(@TempDir Path tempDir) throws Exception {
        Path approvedDir = Files.createDirectories(tempDir.resolve("approved"));
        Path outsideDir = Files.createDirectories(tempDir.resolve("outside"));
        Path danglingTarget = outsideDir.resolve("escape.hpp");
        Path danglingLink = approvedDir.resolve("link.hpp");

        try {
            Files.createSymbolicLink(danglingLink, danglingTarget);
        } catch (UnsupportedOperationException | SecurityException | IOException e) {
            Assumptions.assumeTrue(false, "OS does not permit symlink creation without privileges: " + e.getMessage());
        }

        String b64 = Base64.getEncoder().encodeToString("EVIL".getBytes(StandardCharsets.UTF_8));
        LocalFileDialogService svc = new LocalFileDialogService(true, req -> null);
        svc.approveDirectory(approvedDir);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> svc.saveFileDirect(danglingLink.toString(), b64));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        assertFalse(Files.exists(danglingTarget));

        // Direct save through a dangling directory symlink pointing outside must also be rejected.
        Path danglingSubdirLink = approvedDir.resolve("gen_link");
        Files.createSymbolicLink(danglingSubdirLink, outsideDir.resolve("nonexistent_dir"));
        Path nestedEscape = danglingSubdirLink.resolve("nested.hpp");
        ResponseStatusException nestedEx = assertThrows(ResponseStatusException.class,
                () -> svc.saveFileDirect(nestedEscape.toString(), b64));
        assertEquals(HttpStatus.FORBIDDEN, nestedEx.getStatusCode());
        assertFalse(Files.exists(outsideDir.resolve("nonexistent_dir").resolve("nested.hpp")));
    }

    @Test
    void openingSymlinkedCircuitApprovesBothLexicalAndRealParent(@TempDir Path tempDir) throws Exception {
        Path projDir = Files.createDirectories(tempDir.resolve("proj"));
        Path dataDir = Files.createDirectories(tempDir.resolve("data"));
        Path realIpes = dataDir.resolve("real.ipes");
        Files.writeString(realIpes, "CIRCUIT", StandardCharsets.UTF_8);
        Path linkIpes = projDir.resolve("link.ipes");

        try {
            Files.createSymbolicLink(linkIpes, realIpes);
        } catch (UnsupportedOperationException | SecurityException | IOException e) {
            Assumptions.assumeTrue(false, "OS does not permit symlink creation without privileges: " + e.getMessage());
        }

        String b64 = Base64.getEncoder().encodeToString("#pragma once\n".getBytes(StandardCharsets.UTF_8));
        LocalFileDialogService svc = new LocalFileDialogService(true, req -> linkIpes.toString());
        svc.openCircuit(null);

        // Both lexical parent (/proj) and real target parent (/data) must be approved.
        svc.saveFileDirect(projDir.resolve("generated/a.hpp").toString(), b64);
        assertTrue(Files.isRegularFile(projDir.resolve("generated/a.hpp")));

        svc.saveFileDirect(dataDir.resolve("generated/b.hpp").toString(), b64);
        assertTrue(Files.isRegularFile(dataDir.resolve("generated/b.hpp")));
    }

    @Test
    void readIpesFileReadsExistingAndReturns404Or400(@TempDir Path tempDir) throws Exception {
        Path ipes = tempDir.resolve("existing.ipes");
        byte[] bytes = "CIRCUIT".getBytes(StandardCharsets.UTF_8);
        Files.write(ipes, bytes);
        LocalFileDialogService svc = new LocalFileDialogService(true, req -> null);

        LocalFileDialogService.OpenFileResult res = svc.readIpesFile(ipes.toString());
        assertEquals("picked", res.status());
        assertEquals("existing.ipes", res.name());
        assertArrayEquals(bytes, Base64.getDecoder().decode(res.base64()));

        ResponseStatusException missing = assertThrows(ResponseStatusException.class,
                () -> svc.readIpesFile(tempDir.resolve("missing.ipes").toString()));
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());

        ResponseStatusException badExt = assertThrows(ResponseStatusException.class,
                () -> svc.readIpesFile(tempDir.resolve("secret.dll").toString()));
        assertEquals(HttpStatus.BAD_REQUEST, badExt.getStatusCode());
    }
}
