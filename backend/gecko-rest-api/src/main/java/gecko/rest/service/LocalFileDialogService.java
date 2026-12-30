package gecko.rest.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Launches native OS file-picker dialogs and performs validated local disk I/O
 * for localhost browser/{@code --app} sessions so relative NativeC library paths
 * resolve identically to the Tauri desktop shell.
 */
@Service
public class LocalFileDialogService {

    private static final Logger logger = LoggerFactory.getLogger(LocalFileDialogService.class);

    private static final long DEFAULT_DIALOG_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(10L);
    private static final long STDOUT_JOIN_TIMEOUT_SECONDS = 5L;
    private static final long FORCE_KILL_WAIT_SECONDS = 2L;
    private static final int MAX_STDERR_BYTES = 4096;
    private static final int MAX_SYMLINK_HOPS = 40;

    private static final Set<String> CIRCUIT_EXTENSIONS = Set.of("ipes", "txt");
    private static final Set<String> NATIVE_LIB_EXTENSIONS = Set.of("dll", "so", "dylib");
    private static final Set<String> DIRECT_SAVE_EXTENSIONS = Set.of("ipes", "txt", "h", "hpp", "c", "cpp");

    private static final String WIN_PS_DIALOG_SCRIPT = String.join("\n",
            "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8",
            "Add-Type -AssemblyName System.Windows.Forms",
            "$mode = $env:GECKO_DLG_MODE",
            "$owner = New-Object System.Windows.Forms.Form",
            "$owner.TopMost = $true",
            "$owner.Opacity = 0",
            "$owner.ShowInTaskbar = $false",
            "$owner.Width = 1",
            "$owner.Height = 1",
            "$owner.StartPosition = [System.Windows.Forms.FormStartPosition]::CenterScreen",
            "$owner.FormBorderStyle = [System.Windows.Forms.FormBorderStyle]::None",
            "try {",
            "  if ($mode -eq 'save') {",
            "    $dlg = New-Object System.Windows.Forms.SaveFileDialog",
            "    if ($env:GECKO_DLG_FILENAME) { $dlg.FileName = $env:GECKO_DLG_FILENAME }",
            "    $dlg.AddExtension = $true",
            "    $dlg.OverwritePrompt = $true",
            "  } else {",
            "    $dlg = New-Object System.Windows.Forms.OpenFileDialog",
            "    $dlg.Multiselect = $false",
            "    $dlg.CheckFileExists = $true",
            "  }",
            "  $dlg.Title = $env:GECKO_DLG_TITLE",
            "  $dlg.Filter = $env:GECKO_DLG_FILTER",
            "  if ($env:GECKO_DLG_INIT_DIR -and (Test-Path -LiteralPath $env:GECKO_DLG_INIT_DIR -PathType Container)) {",
            "    $dlg.InitialDirectory = $env:GECKO_DLG_INIT_DIR",
            "  }",
            "  $owner.Show()",
            "  $owner.Activate()",
            "  if ($dlg.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) {",
            "    [Console]::Out.Write($dlg.FileName)",
            "  }",
            "} finally {",
            "  $owner.Close()",
            "  $owner.Dispose()",
            "}"
    );

    public record OpenFileResult(String status, String name, String path, String base64) {
        public static OpenFileResult cancelled() {
            return new OpenFileResult("cancelled", null, null, null);
        }

        public static OpenFileResult picked(String name, String path, String base64) {
            return new OpenFileResult("picked", name, path, base64);
        }
    }

    public record SaveFileResult(String status, String path) {
        public static SaveFileResult cancelled() {
            return new SaveFileResult("cancelled", null);
        }

        public static SaveFileResult saved(String path) {
            return new SaveFileResult("saved", path);
        }
    }

    record DialogRequest(String mode, String title, String filter, String initialDir, String fileName,
                         List<String> extensions) {
    }

    record DialogCommand(ProcessBuilder processBuilder, boolean exitCodeOneIsCancel) {
    }

    static class DialogTimeoutException extends IOException {
        DialogTimeoutException(String message) {
            super(message);
        }
    }

    @FunctionalInterface
    interface DialogRunner {
        /** Returns the selected path, or null/blank if cancelled. */
        String showDialog(DialogRequest request) throws IOException, InterruptedException;
    }

    private final boolean enabled;
    private final DialogRunner dialogRunner;
    private final long dialogTimeoutMs;
    private final String osName;
    private final Function<String, String> envLookup;
    private final Function<String, String> pathFinder;
    private final Set<Path> approvedDirectories = ConcurrentHashMap.newKeySet();

    @Autowired
    public LocalFileDialogService(@Value("${gecko.local-dialogs.enabled:true}") boolean enabled) {
        this(
                enabled,
                null,
                DEFAULT_DIALOG_TIMEOUT_MS,
                System.getProperty("os.name", ""),
                System::getenv,
                exe -> findOnPath(exe, System.getenv("PATH"), System.getProperty("os.name", ""))
        );
    }

    LocalFileDialogService(boolean enabled, DialogRunner dialogRunner) {
        this(enabled, dialogRunner, DEFAULT_DIALOG_TIMEOUT_MS);
    }

    LocalFileDialogService(boolean enabled, DialogRunner dialogRunner, long dialogTimeoutMs) {
        this(
                enabled,
                dialogRunner,
                dialogTimeoutMs,
                System.getProperty("os.name", ""),
                System::getenv,
                exe -> findOnPath(exe, System.getenv("PATH"), System.getProperty("os.name", ""))
        );
    }

    LocalFileDialogService(
            boolean enabled,
            DialogRunner dialogRunner,
            long dialogTimeoutMs,
            String osName,
            Function<String, String> envLookup,
            Function<String, String> pathFinder) {
        this.enabled = enabled;
        this.dialogTimeoutMs = dialogTimeoutMs;
        this.osName = osName != null ? osName : "";
        this.envLookup = envLookup != null ? envLookup : System::getenv;
        this.pathFinder = pathFinder != null
                ? pathFinder
                : exe -> findOnPath(exe, this.envLookup.apply("PATH"), this.osName);
        this.dialogRunner = dialogRunner != null
                ? dialogRunner
                : req -> runOsDialog(req, this.dialogTimeoutMs, this.osName, this.pathFinder);
    }

    static Path canonicalizePath(Path path) {
        return canonicalizePath(path, 0);
    }

    private static Path canonicalizePath(Path path, int depth) {
        if (depth > MAX_SYMLINK_HOPS) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Too many symbolic link hops resolving path");
        }
        Path normalized = path.toAbsolutePath().normalize();
        Deque<Path> missingSegments = new ArrayDeque<>();
        Path cursor = normalized;
        while (cursor != null && !Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) {
            Path name = cursor.getFileName();
            if (name != null) {
                missingSegments.addFirst(name);
            }
            cursor = cursor.getParent();
        }
        if (cursor == null) {
            return normalized;
        }
        Path resolved;
        if (Files.isSymbolicLink(cursor)) {
            if (Files.exists(cursor)) {
                try {
                    resolved = cursor.toRealPath();
                } catch (IOException e) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                            "Unable to resolve symbolic link: " + cursor, e);
                }
            } else {
                try {
                    Path linkTarget = Files.readSymbolicLink(cursor);
                    Path parent = cursor.getParent();
                    Path targetPath = parent != null ? parent.resolve(linkTarget) : linkTarget;
                    for (Path segment : missingSegments) {
                        targetPath = targetPath.resolve(segment);
                    }
                    return canonicalizePath(targetPath, depth + 1);
                } catch (IOException e) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                            "Unable to resolve dangling symbolic link: " + cursor, e);
                }
            }
        } else {
            try {
                resolved = cursor.toRealPath();
            } catch (IOException e) {
                resolved = cursor;
            }
        }
        for (Path segment : missingSegments) {
            resolved = resolved.resolve(segment);
        }
        return resolved.normalize();
    }

    void approveDirectory(Path directory) {
        if (directory != null) {
            approvedDirectories.add(canonicalizePath(directory));
        }
    }

    private void approveParentOf(Path filePath) {
        if (filePath == null) {
            return;
        }
        Path lexical = filePath.toAbsolutePath().normalize();
        Path lexicalParent = lexical.getParent();
        if (lexicalParent != null) {
            approvedDirectories.add(canonicalizePath(lexicalParent));
        }
        if (Files.isSymbolicLink(lexical) && Files.exists(lexical)) {
            try {
                Path realParent = lexical.toRealPath().getParent();
                if (realParent != null) {
                    approvedDirectories.add(canonicalizePath(realParent));
                }
            } catch (IOException e) {
                logger.debug("Could not resolve real parent for symlink {}: {}", lexical, e.getMessage());
            }
        }
    }

    private boolean isInApprovedDirectory(Path target) {
        Path canonical = canonicalizePath(target);
        for (Path approved : approvedDirectories) {
            if (canonical.startsWith(approved)) {
                return true;
            }
        }
        return false;
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                    "Native OS file dialogs are disabled");
        }
    }

    public boolean isAvailable() {
        if (!enabled) {
            return false;
        }
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return pathFinder.apply("powershell.exe") != null;
        }
        if (os.contains("mac")) {
            return pathFinder.apply("osascript") != null;
        }
        if (!hasDisplayEnvironment(envLookup)) {
            return false;
        }
        return pathFinder.apply("zenity") != null || pathFinder.apply("kdialog") != null;
    }

    private static boolean hasDisplayEnvironment(Function<String, String> envLookup) {
        String display = envLookup.apply("DISPLAY");
        if (display != null && !display.isBlank()) {
            return true;
        }
        String wayland = envLookup.apply("WAYLAND_DISPLAY");
        return wayland != null && !wayland.isBlank();
    }

    public OpenFileResult openCircuit(String currentPath) {
        requireEnabled();
        String initDir = resolveInitialDir(currentPath);
        String chosen = invokeDialog(new DialogRequest(
                "open",
                "Open GeckoCIRCUITS Circuit",
                "GeckoCIRCUITS Circuit (*.ipes;*.txt)|*.ipes;*.txt|All Files (*.*)|*.*",
                initDir,
                null,
                List.of("ipes", "txt")
        ));
        if (chosen == null || chosen.isBlank()) {
            return OpenFileResult.cancelled();
        }
        OpenFileResult result = readValidatedFile(chosen, CIRCUIT_EXTENSIONS);
        approveParentOf(Path.of(result.path()));
        return result;
    }

    public OpenFileResult openNativeLibrary(String currentPath) {
        requireEnabled();
        String initDir = resolveInitialDir(currentPath);
        String chosen = invokeDialog(new DialogRequest(
                "open",
                "Attach NativeC Shared Library",
                "Shared Library (*.dll;*.so;*.dylib)|*.dll;*.so;*.dylib|All Files (*.*)|*.*",
                initDir,
                null,
                List.of("dll", "so", "dylib")
        ));
        if (chosen == null || chosen.isBlank()) {
            return OpenFileResult.cancelled();
        }
        return readValidatedFile(chosen, NATIVE_LIB_EXTENSIONS);
    }

    public SaveFileResult saveCircuit(String base64, String suggestedName, String currentPath) {
        requireEnabled();
        byte[] bytes = decodeBase64(base64);
        String sanitized = sanitizeSuggestedFilename(suggestedName);
        String initDir = resolveInitialDir(currentPath);
        String chosen = invokeDialog(new DialogRequest(
                "save",
                "Save GeckoCIRCUITS Circuit",
                "GeckoCIRCUITS Circuit (*.ipes)|*.ipes|All Files (*.*)|*.*",
                initDir,
                sanitized,
                List.of("ipes")
        ));
        if (chosen == null || chosen.isBlank()) {
            return SaveFileResult.cancelled();
        }
        Path target = parsePath(chosen);
        String ext = extensionOf(target);
        if (ext.isEmpty() || !CIRCUIT_EXTENSIONS.contains(ext)) {
            String fileName = target.getFileName().toString().replaceAll("\\.+$", "");
            target = target.resolveSibling(fileName + ".ipes");
        }
        Path normalized = target.toAbsolutePath().normalize();
        writeFileBytes(normalized, bytes);
        approveParentOf(normalized);
        return SaveFileResult.saved(normalized.toString());
    }

    public void saveFileDirect(String path, String base64) {
        requireEnabled();
        Path target = parsePath(path);
        if (target.getParent() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Direct save requires a path with a directory component");
        }
        String ext = extensionOf(target);
        if (!DIRECT_SAVE_EXTENSIONS.contains(ext)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported file extension for direct save: ." + ext);
        }
        Path lexicalTarget = target.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(lexicalTarget)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Direct save refuses to write through symbolic links");
        }
        Path canonical = canonicalizePath(lexicalTarget);
        if (!isInApprovedDirectory(canonical)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Direct save is restricted to directories of opened or saved circuits");
        }
        byte[] bytes = decodeBase64(base64);
        writeFileBytes(canonical, bytes);
    }

    /**
     * Reads an existing {@code .ipes} or {@code .txt} circuit file directly from disk.
     *
     * <p>This intentionally accepts any existing circuit path (rather than requiring prior
     * selection through an OS dialog) so Recent Files persisted in browser {@code localStorage}
     * can be reopened directly after a server restart before any dialog is opened in the new JVM.
     * On success, it approves the file's parent directory (both lexical and real target parent
     * for symlinks) so subsequent saves and generated header writes succeed.</p>
     */
    public OpenFileResult readIpesFile(String path) {
        requireEnabled();
        Path target = parsePath(path);
        String ext = extensionOf(target);
        if (!CIRCUIT_EXTENSIONS.contains(ext)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported circuit file extension: ." + ext);
        }
        if (!Files.isRegularFile(target)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Circuit file not found: " + target);
        }
        OpenFileResult result = readFileBytes(target);
        approveParentOf(Path.of(result.path()));
        return result;
    }

    private OpenFileResult readValidatedFile(String rawPath, Set<String> allowedExtensions) {
        Path target = parsePath(rawPath);
        String ext = extensionOf(target);
        if (!allowedExtensions.contains(ext)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported file extension: ." + ext);
        }
        if (!Files.isRegularFile(target)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Selected file not found: " + target);
        }
        return readFileBytes(target);
    }

    private static OpenFileResult readFileBytes(Path target) {
        try {
            Path normalized = target.toAbsolutePath().normalize();
            byte[] bytes = Files.readAllBytes(normalized);
            String name = normalized.getFileName() != null
                    ? normalized.getFileName().toString()
                    : normalized.toString();
            String base64 = Base64.getEncoder().encodeToString(bytes);
            return OpenFileResult.picked(name, normalized.toString(), base64);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to read file: " + e.getMessage(), e);
        }
    }

    private static void writeFileBytes(Path target, byte[] bytes) {
        try {
            Path normalized = target.toAbsolutePath().normalize();
            if (normalized.getParent() != null) {
                Files.createDirectories(normalized.getParent());
            }
            Files.write(normalized, bytes);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to write file: " + e.getMessage(), e);
        }
    }

    private static byte[] decodeBase64(String base64) {
        if (base64 == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "base64 content is required");
        }
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid base64 encoding: " + e.getMessage(), e);
        }
    }

    private static Path parsePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "path must not be empty");
        }
        try {
            return Path.of(rawPath.trim());
        } catch (InvalidPathException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid path: " + e.getMessage(), e);
        }
    }

    private static String extensionOf(Path path) {
        if (path.getFileName() == null) {
            return "";
        }
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static String sanitizeSuggestedFilename(String suggestedName) {
        if (suggestedName == null || suggestedName.isBlank()) {
            return "circuit.ipes";
        }
        String trimmed = suggestedName.trim();
        int sep = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        String base = sep >= 0 ? trimmed.substring(sep + 1).trim() : trimmed;
        base = base.replaceAll("[<>:\"/\\\\|?*]", "_");
        base = base.replaceAll("[. ]+$", "");
        if (base.isEmpty()) {
            return "circuit.ipes";
        }
        if (base.indexOf('.') < 0) {
            return base + ".ipes";
        }
        return base;
    }

    static String resolveInitialDir(String currentPath) {
        if (currentPath != null && !currentPath.isBlank()) {
            try {
                Path p = Path.of(currentPath.trim());
                Path parent = p.getParent();
                if (parent != null && Files.isDirectory(parent)) {
                    return parent.toAbsolutePath().normalize().toString();
                }
            } catch (InvalidPathException ignored) {
                // ALLOWED: malformed initial path falls back to Documents / user.home below
            }
        }
        String userHome = System.getProperty("user.home", "");
        if (!userHome.isBlank()) {
            Path docs = Path.of(userHome, "Documents");
            if (Files.isDirectory(docs)) {
                return docs.toAbsolutePath().normalize().toString();
            }
            Path home = Path.of(userHome);
            if (Files.isDirectory(home)) {
                return home.toAbsolutePath().normalize().toString();
            }
        }
        return "";
    }

    private String invokeDialog(DialogRequest request) {
        try {
            return dialogRunner.showDialog(request);
        } catch (DialogTimeoutException e) {
            logger.warn("Local OS file dialog timed out: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,
                    "Native file dialog timed out", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "File dialog was interrupted", e);
        } catch (IOException e) {
            logger.warn("Local OS file dialog failed: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to open native file dialog: " + e.getMessage(), e);
        }
    }

    private static String runOsDialog(
            DialogRequest request,
            long timeoutMs,
            String osName,
            Function<String, String> pathFinder)
            throws IOException, InterruptedException {
        return runProcessWithTimeout(buildOsDialogCommand(request, osName, pathFinder), timeoutMs);
    }

    static DialogCommand buildOsDialogCommand(
            DialogRequest request,
            String osName,
            Function<String, String> pathFinder) throws IOException {
        String os = osName != null ? osName.toLowerCase(Locale.ROOT) : "";
        ProcessBuilder pb;
        if (os.contains("win")) {
            String powershell = pathFinder.apply("powershell.exe");
            if (powershell == null) {
                throw new IOException("powershell.exe not found on PATH or standard Windows location");
            }
            String encoded = Base64.getEncoder()
                    .encodeToString(WIN_PS_DIALOG_SCRIPT.getBytes(StandardCharsets.UTF_16LE));
            pb = new ProcessBuilder(
                    powershell, "-NoProfile", "-NonInteractive", "-STA", "-EncodedCommand", encoded);
            Map<String, String> env = pb.environment();
            env.put("GECKO_DLG_MODE", request.mode());
            env.put("GECKO_DLG_TITLE", request.title());
            env.put("GECKO_DLG_FILTER", request.filter());
            env.put("GECKO_DLG_INIT_DIR", request.initialDir() != null ? request.initialDir() : "");
            env.put("GECKO_DLG_FILENAME", request.fileName() != null ? request.fileName() : "");
            return new DialogCommand(pb, false);
        }
        if (os.contains("mac")) {
            // Note: `of type` is intentionally omitted on macOS `choose file` because gzipped
            // .ipes files lack a registered UTI and macOS 12+ greys them out if `of type` is set;
            // Java validates extensions after selection.
            String script = "save".equals(request.mode())
                    ? "activate\n"
                      + "set t to system attribute \"GECKO_DLG_TITLE\"\n"
                      + "set d to system attribute \"GECKO_DLG_INIT_DIR\"\n"
                      + "set f to system attribute \"GECKO_DLG_FILENAME\"\n"
                      + "try\n"
                      + "  set loc to missing value\n"
                      + "  if d is not \"\" then\n"
                      + "    try\n"
                      + "      set loc to (POSIX file d) as alias\n"
                      + "    end try\n"
                      + "  end if\n"
                      + "  if loc is not missing value then\n"
                      + "    POSIX path of (choose file name with prompt t default name f default location loc)\n"
                      + "  else\n"
                      + "    POSIX path of (choose file name with prompt t default name f)\n"
                      + "  end if\n"
                      + "on error number -128\n"
                      + "  return \"\"\n"
                      + "end try"
                    : "activate\n"
                      + "set t to system attribute \"GECKO_DLG_TITLE\"\n"
                      + "set d to system attribute \"GECKO_DLG_INIT_DIR\"\n"
                      + "try\n"
                      + "  set loc to missing value\n"
                      + "  if d is not \"\" then\n"
                      + "    try\n"
                      + "      set loc to (POSIX file d) as alias\n"
                      + "    end try\n"
                      + "  end if\n"
                      + "  if loc is not missing value then\n"
                      + "    POSIX path of (choose file with prompt t default location loc)\n"
                      + "  else\n"
                      + "    POSIX path of (choose file with prompt t)\n"
                      + "  end if\n"
                      + "on error number -128\n"
                      + "  return \"\"\n"
                      + "end try";
            String osascript = pathFinder.apply("osascript");
            if (osascript == null) {
                osascript = "osascript";
            }
            pb = new ProcessBuilder(osascript, "-e", script);
            Map<String, String> env = pb.environment();
            env.put("GECKO_DLG_TITLE", request.title());
            env.put("GECKO_DLG_INIT_DIR", request.initialDir() != null ? request.initialDir() : "");
            env.put("GECKO_DLG_FILENAME", request.fileName() != null ? request.fileName() : "");
            return new DialogCommand(pb, false);
        }

        String zenity = pathFinder.apply("zenity");
        if (zenity != null) {
            java.util.ArrayList<String> cmd = new java.util.ArrayList<>();
            cmd.add(zenity);
            cmd.add("--file-selection");
            cmd.add("--title=" + request.title());
            if ("save".equals(request.mode())) {
                cmd.add("--save");
                cmd.add("--confirm-overwrite");
            }
            if (request.extensions() != null && !request.extensions().isEmpty()) {
                String patterns = request.extensions().stream()
                        .map(ext -> "*." + ext)
                        .collect(Collectors.joining(" "));
                cmd.add("--file-filter=Supported files (" + patterns + ") | " + patterns);
                cmd.add("--file-filter=All files | *");
            }
            if (request.initialDir() != null && !request.initialDir().isBlank()) {
                String dir = request.initialDir();
                String fn = request.fileName() != null ? request.fileName() : "";
                if (fn.isBlank()) {
                    String withSlash = dir.endsWith("/") ? dir : dir + "/";
                    cmd.add("--filename=" + withSlash);
                } else {
                    String sep = dir.endsWith("/") ? "" : "/";
                    cmd.add("--filename=" + dir + sep + fn);
                }
            }
            return new DialogCommand(new ProcessBuilder(cmd), true);
        }

        String kdialog = pathFinder.apply("kdialog");
        if (kdialog == null) {
            throw new IOException("No supported dialog tool (zenity/kdialog) found on PATH");
        }
        boolean isSave = "save".equals(request.mode());
        String flag = isSave ? "--getsavefilename" : "--getopenfilename";
        String start = (request.initialDir() != null && !request.initialDir().isBlank())
                ? request.initialDir() : ".";
        if (isSave && request.fileName() != null && !request.fileName().isBlank()) {
            String sep = start.endsWith("/") ? "" : "/";
            start = start + sep + request.fileName();
        } else if (!isSave && !start.endsWith("/")) {
            start = start + "/";
        }
        java.util.ArrayList<String> cmd = new java.util.ArrayList<>();
        cmd.add(kdialog);
        cmd.add(flag);
        cmd.add(start);
        if (request.extensions() != null && !request.extensions().isEmpty()) {
            String patterns = request.extensions().stream()
                    .map(ext -> "*." + ext)
                    .collect(Collectors.joining(" "));
            cmd.add(patterns + "|Supported files\n*|All files");
        }
        cmd.add("--title");
        cmd.add(request.title());
        return new DialogCommand(new ProcessBuilder(cmd), true);
    }

    static String runProcessWithTimeout(ProcessBuilder pb, long timeoutMs)
            throws IOException, InterruptedException {
        return runProcessWithTimeout(new DialogCommand(pb, false), timeoutMs);
    }

    static String runProcessWithTimeout(DialogCommand command, long timeoutMs)
            throws IOException, InterruptedException {
        Process process = command.processBuilder().start();
        ExecutorService ioExecutor = Executors.newVirtualThreadPerTaskExecutor();
        Future<byte[]> stdoutFuture = ioExecutor.submit(() -> process.getInputStream().readAllBytes());
        Future<String> stderrFuture = ioExecutor.submit(() -> {
            try {
                return readBoundedAndDrain(process.getErrorStream(), MAX_STDERR_BYTES);
            } catch (IOException e) {
                return "";
            }
        });

        try {
            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                destroyProcessTree(process);
                process.waitFor(FORCE_KILL_WAIT_SECONDS, TimeUnit.SECONDS);
                stdoutFuture.cancel(true);
                stderrFuture.cancel(true);
                throw new DialogTimeoutException("File dialog timed out after " + timeoutMs + " ms");
            }
            byte[] stdout;
            String stderr;
            try {
                stdout = stdoutFuture.get(STDOUT_JOIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                stderr = stderrFuture.get(STDOUT_JOIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof IOException ioe) {
                    throw ioe;
                }
                throw new IOException("Failed to read dialog output", cause);
            } catch (TimeoutException e) {
                stdoutFuture.cancel(true);
                stderrFuture.cancel(true);
                throw new IOException("Timed out reading dialog output", e);
            }
            int exitCode = process.exitValue();
            if (exitCode == 1 && command.exitCodeOneIsCancel()) {
                return null;
            }
            if (exitCode != 0) {
                String detail = (stderr != null && !stderr.isBlank())
                        ? ": " + stderr.trim()
                        : "";
                throw new IOException("File dialog exited with code " + exitCode + detail);
            }
            String output = stripTrailingNewlines(new String(stdout, StandardCharsets.UTF_8));
            return output.isEmpty() ? null : output;
        } catch (InterruptedException e) {
            destroyProcessTree(process);
            stdoutFuture.cancel(true);
            stderrFuture.cancel(true);
            throw e;
        } finally {
            closeQuietly(process.getInputStream());
            closeQuietly(process.getErrorStream());
            closeQuietly(process.getOutputStream());
            ioExecutor.shutdownNow();
            try {
                ioExecutor.awaitTermination(FORCE_KILL_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // ALLOWED: best-effort close to unblock pipe readers on process shutdown
        }
    }

    private static void destroyProcessTree(Process process) {
        try {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (Exception ignored) {
            // ALLOWED: best-effort cleanup of descendant processes during forced kill
        }
        process.destroyForcibly();
    }

    static String stripTrailingNewlines(String value) {
        int end = value.length();
        while (end > 0) {
            char c = value.charAt(end - 1);
            if (c == '\n' || c == '\r') {
                end--;
            } else {
                break;
            }
        }
        return end == value.length() ? value : value.substring(0, end);
    }

    private static String readBoundedAndDrain(InputStream stream, int maxBytes) throws IOException {
        ByteArrayOutputStream captured = new ByteArrayOutputStream(Math.min(maxBytes, 1024));
        byte[] buffer = new byte[1024];
        int read;
        while ((read = stream.read(buffer)) != -1) {
            int remaining = maxBytes - captured.size();
            if (remaining > 0) {
                captured.write(buffer, 0, Math.min(remaining, read));
            }
        }
        return captured.toString(StandardCharsets.UTF_8);
    }

    private static String findOnPath(String executable, String pathEnv, String osName) {
        if (pathEnv != null && !pathEnv.isBlank()) {
            String separator = System.getProperty("path.separator", ":");
            for (String dir : pathEnv.split(java.util.regex.Pattern.quote(separator))) {
                if (dir.isBlank()) {
                    continue;
                }
                try {
                    Path candidate = Path.of(dir.trim(), executable);
                    if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                        return candidate.toString();
                    }
                } catch (InvalidPathException ignored) {
                    // ALLOWED: skip malformed PATH entries while scanning executable locations
                }
            }
        }
        String os = osName != null ? osName.toLowerCase(Locale.ROOT) : "";
        List<String> fallbacks = List.of();
        if (os.contains("win") && "powershell.exe".equalsIgnoreCase(executable)) {
            String systemRoot = System.getenv("SystemRoot");
            if (systemRoot == null || systemRoot.isBlank()) {
                systemRoot = "C:\\Windows";
            }
            fallbacks = List.of(systemRoot + "\\System32\\WindowsPowerShell\\v1.0\\powershell.exe");
        } else if (os.contains("mac") && "osascript".equals(executable)) {
            fallbacks = List.of("/usr/bin/osascript");
        } else if (!os.contains("win") && !os.contains("mac")) {
            if ("zenity".equals(executable)) {
                fallbacks = List.of("/usr/bin/zenity");
            } else if ("kdialog".equals(executable)) {
                fallbacks = List.of("/usr/bin/kdialog");
            }
        }
        for (String fallback : fallbacks) {
            Path candidate = Path.of(fallback);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }
        return null;
    }
}
