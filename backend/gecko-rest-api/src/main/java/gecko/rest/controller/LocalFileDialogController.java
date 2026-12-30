package gecko.rest.controller;

import gecko.rest.service.LocalFileDialogService;
import gecko.rest.service.LocalFileDialogService.OpenFileResult;
import gecko.rest.service.LocalFileDialogService.SaveFileResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loopback-only endpoints that expose native OS open/save file dialogs and
 * validated direct disk I/O to localhost browser/{@code --app} sessions.
 */
@RestController
@RequestMapping("/api/v1/local-fs")
@Tag(name = "Local File Dialogs", description = "Loopback-only native OS file picker and disk I/O bridge")
public class LocalFileDialogController {

    public record PathHintRequest(String currentPath) {
    }

    public record ReadIpesRequest(String path) {
    }

    public record SaveCircuitRequest(String base64, String suggestedName, String currentPath) {
    }

    public record SaveFileDirectRequest(String path, String base64) {
    }

    private final LocalFileDialogService dialogService;

    @Autowired
    public LocalFileDialogController(LocalFileDialogService dialogService) {
        this.dialogService = dialogService;
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Check whether native OS file dialogs are available")
    public ResponseEntity<Map<String, Object>> capabilities(
            HttpServletRequest request,
            HttpServletResponse response) {
        requireLoopback(request, response);
        return ResponseEntity.ok(Map.of("available", dialogService.isAvailable()));
    }

    @PostMapping("/open-circuit")
    @Operation(summary = "Open a native OS file picker for .ipes/.txt circuits")
    public ResponseEntity<OpenFileResult> openCircuit(
            HttpServletRequest request,
            HttpServletResponse response,
            @RequestBody(required = false) PathHintRequest body) {
        requireLoopback(request, response);
        requireAvailable();
        String currentPath = body != null ? body.currentPath() : null;
        return ResponseEntity.ok(dialogService.openCircuit(currentPath));
    }

    @PostMapping("/open-native-library")
    @Operation(summary = "Open a native OS file picker for .dll/.so/.dylib shared libraries")
    public ResponseEntity<OpenFileResult> openNativeLibrary(
            HttpServletRequest request,
            HttpServletResponse response,
            @RequestBody(required = false) PathHintRequest body) {
        requireLoopback(request, response);
        requireAvailable();
        String currentPath = body != null ? body.currentPath() : null;
        return ResponseEntity.ok(dialogService.openNativeLibrary(currentPath));
    }

    @PostMapping("/save-circuit")
    @Operation(summary = "Open a native OS save dialog and write a .ipes circuit")
    public ResponseEntity<SaveFileResult> saveCircuit(
            HttpServletRequest request,
            HttpServletResponse response,
            @RequestBody SaveCircuitRequest body) {
        requireLoopback(request, response);
        requireAvailable();
        return ResponseEntity.ok(dialogService.saveCircuit(
                body.base64(), body.suggestedName(), body.currentPath()));
    }

    @PostMapping("/save-file")
    @Operation(summary = "Directly write an allowed file type (.ipes, .txt, .h, .hpp, .c, .cpp) to disk")
    public ResponseEntity<Map<String, Object>> saveFileDirect(
            HttpServletRequest request,
            HttpServletResponse response,
            @RequestBody SaveFileDirectRequest body) {
        requireLoopback(request, response);
        requireAvailable();
        dialogService.saveFileDirect(body.path(), body.base64());
        return ResponseEntity.ok(Map.of("saved", true));
    }

    @PostMapping("/read-ipes")
    @Operation(summary = "Read an existing .ipes/.txt circuit from disk")
    public ResponseEntity<OpenFileResult> readIpesFile(
            HttpServletRequest request,
            HttpServletResponse response,
            @RequestBody ReadIpesRequest body) {
        requireLoopback(request, response);
        requireAvailable();
        return ResponseEntity.ok(dialogService.readIpesFile(body.path()));
    }

    private void requireAvailable() {
        if (!dialogService.isAvailable()) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                    "Native OS file dialogs are disabled or unavailable on this host");
        }
    }

    static final String LOCAL_FS_GUARD_HEADER = "X-Gecko-Local-Fs-Guard";

    private static final List<String> PROXY_HEADERS = List.of(
            "X-Forwarded-For", "Forwarded", "X-Real-IP", "X-Forwarded-Host");

    private static final int MIN_PORT = 1;
    private static final int MAX_PORT = 65535;
    private static final int DEFAULT_HTTP_PORT = 80;
    private static final int DEFAULT_HTTPS_PORT = 443;

    private static ResponseStatusException forbiddenLoopback(HttpServletResponse response, String message) {
        response.setHeader(LOCAL_FS_GUARD_HEADER, "rejected");
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }

    private static void requireLoopback(HttpServletRequest request, HttpServletResponse response) {
        for (String header : PROXY_HEADERS) {
            String value = request.getHeader(header);
            if (value != null && !value.isBlank()) {
                throw forbiddenLoopback(response,
                        "Local file dialogs are restricted to direct loopback connections");
            }
        }
        String remoteAddr = request.getRemoteAddr();
        if (!isNumericLoopbackIp(remoteAddr)) {
            throw forbiddenLoopback(response,
                    "Local file dialogs are restricted to numeric loopback remote addresses");
        }

        String hostHeader = request.getHeader("Host");
        Integer hostPort = null;
        if (hostHeader != null && !hostHeader.isBlank()) {
            HostAndPort parsedHost = parseHostHeader(hostHeader.trim());
            if (parsedHost == null || !isLoopbackHostname(parsedHost.host())) {
                throw forbiddenLoopback(response,
                        "Local file dialogs require a loopback Host header");
            }
            hostPort = parsedHost.port();
        }

        String originHeader = request.getHeader("Origin");
        if (originHeader != null && !originHeader.isBlank()) {
            verifyOriginMatchesRequest(originHeader.trim(), request, response, hostPort);
        }
    }

    private static void verifyOriginMatchesRequest(
            String originHeader,
            HttpServletRequest request,
            HttpServletResponse response,
            Integer hostPort) {
        URI origin;
        try {
            origin = URI.create(originHeader);
        } catch (IllegalArgumentException e) {
            throw forbiddenLoopback(response,
                    "Invalid Origin header for local file dialog request");
        }
        String originScheme = origin.getScheme();
        String originHost = origin.getHost();
        if (originScheme == null || originHost == null || origin.getUserInfo() != null) {
            throw forbiddenLoopback(response,
                    "Local file dialogs require a valid loopback Origin header");
        }
        String reqScheme = request.getScheme();
        if (reqScheme == null || !originScheme.equalsIgnoreCase(reqScheme)) {
            throw forbiddenLoopback(response,
                    "Origin scheme does not match request scheme");
        }
        String normalizedOriginHost = stripBrackets(originHost).toLowerCase(Locale.ROOT);
        if (!isLoopbackHostname(normalizedOriginHost)) {
            throw forbiddenLoopback(response,
                    "Local file dialogs require a loopback Origin header");
        }
        int originPort = normalizePort(origin.getPort(), originScheme);
        int expectedPort = hostPort != null
                ? hostPort
                : normalizePort(request.getServerPort(), reqScheme);
        if (originPort <= 0 || originPort != expectedPort) {
            throw forbiddenLoopback(response,
                    "Origin port does not match request Host");
        }
    }

    private record HostAndPort(String host, Integer port) {
    }

    private static HostAndPort parseHostHeader(String hostHeader) {
        if (hostHeader.isEmpty()) {
            return null;
        }
        String host;
        String portStr = null;
        if (hostHeader.startsWith("[")) {
            int close = hostHeader.indexOf(']');
            if (close <= 1) {
                return null;
            }
            host = hostHeader.substring(1, close);
            if (close + 1 < hostHeader.length()) {
                if (hostHeader.charAt(close + 1) != ':') {
                    return null;
                }
                portStr = hostHeader.substring(close + 2);
            }
        } else {
            int colon = hostHeader.indexOf(':');
            if (colon >= 0) {
                if (hostHeader.indexOf(':', colon + 1) >= 0) {
                    return null;
                }
                host = hostHeader.substring(0, colon);
                portStr = hostHeader.substring(colon + 1);
            } else {
                host = hostHeader;
            }
        }
        Integer port = null;
        if (portStr != null) {
            if (portStr.isEmpty()) {
                return null;
            }
            try {
                int parsed = Integer.parseInt(portStr);
                if (parsed < MIN_PORT || parsed > MAX_PORT) {
                    return null;
                }
                port = parsed;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new HostAndPort(host.toLowerCase(Locale.ROOT), port);
    }

    private static int normalizePort(int port, String scheme) {
        if (port > 0) {
            return port;
        }
        if ("https".equalsIgnoreCase(scheme)) {
            return DEFAULT_HTTPS_PORT;
        }
        if ("http".equalsIgnoreCase(scheme)) {
            return DEFAULT_HTTP_PORT;
        }
        return -1;
    }

    private static String stripBrackets(String host) {
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    private static boolean isLoopbackHostname(String host) {
        return "localhost".equals(host) || isNumericLoopbackIp(host);
    }

    private static boolean isNumericLoopbackIp(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String addr = stripBrackets(raw.trim());
        int zone = addr.indexOf('%');
        if (zone >= 0) {
            addr = addr.substring(0, zone);
        }
        if (addr.indexOf(':') < 0) {
            byte[] ipv4 = parseIpv4(addr);
            return ipv4 != null && (ipv4[0] & 0xFF) == 127;
        }
        byte[] ipv6 = parseIpv6(addr);
        if (ipv6 == null) {
            return false;
        }
        // ::1
        boolean allZeroPrefix = true;
        for (int i = 0; i < 15; i++) {
            if (ipv6[i] != 0) {
                allZeroPrefix = false;
                break;
            }
        }
        if (allZeroPrefix && ipv6[15] == 1) {
            return true;
        }
        // IPv4-mapped IPv6 ::ffff:127.x.x.x
        for (int i = 0; i < 10; i++) {
            if (ipv6[i] != 0) {
                return false;
            }
        }
        return (ipv6[10] & 0xFF) == 0xFF
                && (ipv6[11] & 0xFF) == 0xFF
                && (ipv6[12] & 0xFF) == 127;
    }

    private static byte[] parseIpv4(String s) {
        String[] parts = s.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) {
            String p = parts[i];
            if (p.isEmpty() || p.length() > 3) {
                return null;
            }
            int val = 0;
            for (int j = 0; j < p.length(); j++) {
                char c = p.charAt(j);
                if (c < '0' || c > '9') {
                    return null;
                }
                val = val * 10 + (c - '0');
            }
            if (val > 255) {
                return null;
            }
            out[i] = (byte) val;
        }
        return out;
    }

    private static byte[] parseIpv6(String s) {
        int doubleColon = s.indexOf("::");
        if (doubleColon >= 0 && s.indexOf("::", doubleColon + 2) >= 0) {
            return null;
        }
        String[] headParts = new String[0];
        String[] tailParts = new String[0];
        if (doubleColon >= 0) {
            String head = s.substring(0, doubleColon);
            String tail = s.substring(doubleColon + 2);
            if (!head.isEmpty()) {
                headParts = head.split(":", -1);
            }
            if (!tail.isEmpty()) {
                tailParts = tail.split(":", -1);
            }
        } else {
            headParts = s.split(":", -1);
        }

        byte[] out = new byte[16];
        int headWords = parseIpv6Segment(headParts, out, 0, doubleColon < 0);
        if (headWords < 0) {
            return null;
        }

        byte[] tailBuf = new byte[16];
        int tailWords = parseIpv6Segment(tailParts, tailBuf, 0, true);
        if (tailWords < 0) {
            return null;
        }

        if (doubleColon >= 0) {
            if (headWords + tailWords >= 8) {
                return null;
            }
        } else {
            if (headWords != 8) {
                return null;
            }
        }

        int tailByteLen = tailWords * 2;
        System.arraycopy(tailBuf, 0, out, 16 - tailByteLen, tailByteLen);
        return out;
    }

    private static int parseIpv6Segment(String[] parts, byte[] out, int wordOffset, boolean allowTrailingIpv4) {
        int words = 0;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) {
                return -1;
            }
            if (part.indexOf('.') >= 0) {
                if (!allowTrailingIpv4 || i != parts.length - 1) {
                    return -1;
                }
                byte[] ipv4 = parseIpv4(part);
                if (ipv4 == null || wordOffset + words + 2 > 8) {
                    return -1;
                }
                int bytePos = (wordOffset + words) * 2;
                System.arraycopy(ipv4, 0, out, bytePos, 4);
                words += 2;
            } else {
                if (part.length() > 4 || wordOffset + words + 1 > 8) {
                    return -1;
                }
                int val;
                try {
                    val = Integer.parseInt(part, 16);
                } catch (NumberFormatException e) {
                    return -1;
                }
                if (val < 0 || val > 0xFFFF) {
                    return -1;
                }
                int bytePos = (wordOffset + words) * 2;
                out[bytePos] = (byte) ((val >>> 8) & 0xFF);
                out[bytePos + 1] = (byte) (val & 0xFF);
                words += 1;
            }
        }
        return words;
    }
}
