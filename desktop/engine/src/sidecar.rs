//! Engine process handling: resolving the bundled engine, building its
//! command line, spawning with log capture, and guaranteed teardown.

use std::io::{BufRead, BufReader, Write};
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::mpsc::{channel, Receiver};
use std::thread;

/// Locations of the bundled Java runtime and REST engine jar inside the
/// installer's resource directory (`engine/runtime/bin/java` or `java.exe`,
/// `engine/gecko-rest-api.jar`).
#[derive(Debug)]
pub struct EnginePaths {
    pub java: PathBuf,
    pub jar: PathBuf,
}

pub fn java_binary_name() -> &'static str {
    if cfg!(windows) {
        "java.exe"
    } else {
        "java"
    }
}

/// Resolves the engine under the given resource directory. The bundled jlink
/// runtime is required — silently using an unknown system Java would fail
/// later with a class-version error, which is much harder to diagnose.
pub fn engine_paths(resource_dir: &Path) -> Result<EnginePaths, String> {
    let base = resource_dir.join("engine");
    let jar = base.join("gecko-rest-api.jar");
    if !jar.is_file() {
        return Err(format!("engine jar not found: {}", jar.display()));
    }
    let java = base.join("runtime").join("bin").join(java_binary_name());
    if !java.is_file() {
        return Err(format!(
            "bundled Java runtime not found: {}",
            java.display()
        ));
    }
    Ok(EnginePaths { java, jar })
}

/// Returns the sibling JDK 25 AOT cache path (`gecko-rest-api.aot`) when present
/// alongside the engine jar.
pub fn aot_cache_path(jar: &Path) -> Option<PathBuf> {
    let aot = jar.with_file_name("gecko-rest-api.aot");
    aot.is_file().then_some(aot)
}

/// Command line for the engine: desktop Spring profile, local-only, ephemeral
/// port (printed via the `GECKO_READY` line), heap sized like the existing
/// launchers, optional JDK 25 AOT cache when `gecko-rest-api.aot` sits next to
/// the jar, and the shell's PID for `ParentWatchdog`.
pub fn build_java_args(jar: &Path, parent_pid: u32) -> Vec<String> {
    let mut args = vec!["-Xmx2g".to_string()];
    if let Some(aot_cache) = aot_cache_path(jar) {
        args.push(format!("-XX:AOTCache={}", aot_cache.to_string_lossy()));
    }
    args.extend([
        // C-library blocks (typ 88) bind native code via the FFM API
        "--enable-native-access=ALL-UNNAMED".to_string(),
        "-jar".to_string(),
        jar.to_string_lossy().into_owned(),
        "--spring.profiles.active=desktop".to_string(),
        "--server.port=0".to_string(),
        "--server.address=127.0.0.1".to_string(),
        format!("--gecko.parent-pid={parent_pid}"),
    ]);
    args
}

/// A running engine JVM; killed and reaped on drop so quitting the shell
/// never leaks the backend.
pub struct EngineProcess {
    child: Option<Child>,
}

impl EngineProcess {
    fn new(child: Child) -> Self {
        Self { child: Some(child) }
    }

    #[cfg(test)]
    fn for_tests(child: Child) -> Self {
        Self::new(child)
    }

    pub fn kill(&mut self) {
        if let Some(mut child) = self.child.take() {
            let _ = child.kill();
            let _ = child.wait();
        }
    }
}

impl Drop for EngineProcess {
    fn drop(&mut self) {
        self.kill();
    }
}

/// Spawned engine plus the channel feeding its stdout lines (for the
/// readiness handshake).
pub struct SpawnedEngine {
    pub process: EngineProcess,
    pub stdout_lines: Receiver<String>,
}

/// Spawns the engine JVM, piping stdout line-by-line into a channel and both
/// streams into log files next to the given log path.
pub fn spawn(
    paths: &EnginePaths,
    log_path: &Path,
    parent_pid: u32,
) -> std::io::Result<SpawnedEngine> {
    let mut command = Command::new(&paths.java);
    command
        .args(build_java_args(&paths.jar, parent_pid))
        // Route the engine's rolling rest-api.log next to engine.log instead
        // of a CWD-relative path (which may be an unwritable install dir) —
        // "Open engine logs" then shows both files.
        .env(
            "GECKO_LOG_DIR",
            log_path.parent().unwrap_or_else(|| Path::new(".")),
        );
    if let Some(res_dir) = paths.jar.parent().and_then(|p| p.parent()) {
        for candidate in [
            res_dir.join("examples"),
            res_dir.join("_up_").join("_up_").join("examples"),
        ] {
            if candidate.is_dir() {
                command.env("GECKO_EXAMPLES_DIR", candidate);
                break;
            }
        }
    }
    command.stdout(Stdio::piped()).stderr(Stdio::piped());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        // 0x08000000 = CREATE_NO_WINDOW: no console window may flash
        command.creation_flags(0x0800_0000);
    }
    let mut child = command.spawn()?;

    let stdout = child.stdout.take().expect("stdout was piped");
    let stderr = child.stderr.take().expect("stderr was piped");

    let (sender, receiver) = channel();
    let log_file = std::fs::OpenOptions::new()
        .create(true)
        .append(true)
        .open(log_path)?;
    let log_writer = std::sync::Arc::new(std::sync::Mutex::new(log_file));

    let writer_out = std::sync::Arc::clone(&log_writer);
    thread::spawn(move || {
        let reader = BufReader::new(stdout);
        for line in reader.lines().map_while(Result::ok) {
            let _ = sender.send(line.clone());
            if let Ok(mut file) = writer_out.lock() {
                let _ = writeln!(file, "{line}");
            }
        }
    });

    let writer_err = std::sync::Arc::clone(&log_writer);
    thread::spawn(move || {
        let reader = BufReader::new(stderr);
        for line in reader.lines().map_while(Result::ok) {
            if let Ok(mut file) = writer_err.lock() {
                let _ = writeln!(file, "{line}");
            }
        }
    });

    Ok(SpawnedEngine {
        process: EngineProcess::new(child),
        stdout_lines: receiver,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_bundled_runtime_when_present() {
        let root = tempfile_dir();
        let jar = root.join("engine").join("gecko-rest-api.jar");
        let java = root
            .join("engine")
            .join("runtime")
            .join("bin")
            .join(java_binary_name());
        std::fs::create_dir_all(java.parent().unwrap()).unwrap();
        std::fs::write(&jar, b"jar").unwrap();
        std::fs::write(&java, b"java").unwrap();

        let paths = engine_paths(&root).expect("should resolve");
        assert_eq!(paths.java, java);
        assert_eq!(paths.jar, jar);
        cleanup(&root);
    }

    #[test]
    fn rejects_when_bundled_runtime_is_missing() {
        let root = tempfile_dir();
        let jar = root.join("engine").join("gecko-rest-api.jar");
        std::fs::create_dir_all(jar.parent().unwrap()).unwrap();
        std::fs::write(&jar, b"jar").unwrap();

        let error = engine_paths(&root).unwrap_err();
        assert!(error.contains("runtime not found"), "got: {error}");
        cleanup(&root);
    }

    #[test]
    fn rejects_when_jar_is_missing() {
        let root = tempfile_dir();
        std::fs::create_dir_all(root.join("engine")).unwrap();
        let error = engine_paths(&root).unwrap_err();
        assert!(error.contains("jar not found"), "got: {error}");
        cleanup(&root);
    }

    #[test]
    fn java_args_cover_profile_port_address_heap_and_watchdog() {
        let args = build_java_args(Path::new("/opt/engine/gecko-rest-api.jar"), 4242);
        assert_eq!(
            args,
            vec![
                "-Xmx2g".to_string(),
                "--enable-native-access=ALL-UNNAMED".to_string(),
                "-jar".to_string(),
                "/opt/engine/gecko-rest-api.jar".to_string(),
                "--spring.profiles.active=desktop".to_string(),
                "--server.port=0".to_string(),
                "--server.address=127.0.0.1".to_string(),
                "--gecko.parent-pid=4242".to_string(),
            ]
        );
    }

    #[test]
    fn java_args_include_aot_cache_when_present_and_omit_when_absent() {
        let root = tempfile_dir();
        let jar = root.join("gecko-rest-api.jar");
        std::fs::write(&jar, b"jar").unwrap();

        let without_aot = build_java_args(&jar, 99);
        assert!(
            !without_aot.iter().any(|a| a.starts_with("-XX:AOTCache=")),
            "must omit -XX:AOTCache when absent: {without_aot:?}"
        );
        assert!(aot_cache_path(&jar).is_none());

        let aot = root.join("gecko-rest-api.aot");
        std::fs::write(&aot, b"aot").unwrap();
        let with_aot = build_java_args(&jar, 99);
        let expected_flag = format!("-XX:AOTCache={}", aot.to_string_lossy());
        assert!(
            with_aot.contains(&expected_flag),
            "expected {expected_flag} in {with_aot:?}"
        );
        assert_eq!(aot_cache_path(&jar).as_deref(), Some(aot.as_path()));
        cleanup(&root);
    }

    #[test]
    fn kill_terminates_the_child() {
        let mut command = long_running_test_process();
        let child = command.spawn().expect("spawn test process");
        let mut process = EngineProcess::for_tests(child);
        process.kill();
        // kill() consumed the child; a second kill is a safe no-op
        process.kill();
    }

    #[cfg(windows)]
    fn long_running_test_process() -> Command {
        let mut command = Command::new("ping");
        command.args(["-n", "30", "127.0.0.1"]);
        command
    }

    #[cfg(not(windows))]
    fn long_running_test_process() -> Command {
        let mut command = Command::new("sleep");
        command.arg("30");
        command
    }

    fn tempfile_dir() -> PathBuf {
        static COUNTER: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);
        let unique = COUNTER.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
        let dir =
            std::env::temp_dir().join(format!("gecko-engine-test-{}-{unique}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn cleanup(dir: &Path) {
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn java_binary_name_matches_runtime_platform() {
        let expected = if cfg!(windows) { "java.exe" } else { "java" };
        assert_eq!(java_binary_name(), expected);
    }

    #[test]
    fn kill_and_drop_terminate_the_child_process() {
        let child = long_running_test_process()
            .spawn()
            .expect("spawn kill test process");
        let kill_pid = child.id();
        let mut process = EngineProcess::for_tests(child);
        process.kill();
        assert!(
            process.child.is_none(),
            "kill must consume the child handle"
        );
        wait_until_dead(kill_pid);

        let child = long_running_test_process()
            .spawn()
            .expect("spawn drop test process");
        let drop_pid = child.id();
        drop(EngineProcess::for_tests(child));
        wait_until_dead(drop_pid);
    }

    fn wait_until_dead(pid: u32) {
        for _ in 0..100 {
            if !process_exists(pid) {
                return;
            }
            std::thread::sleep(std::time::Duration::from_millis(20));
        }
        force_kill(pid);
        panic!("EngineProcess failed to terminate child {pid}");
    }

    #[cfg(windows)]
    fn process_exists(pid: u32) -> bool {
        std::process::Command::new("tasklist")
            .args(["/FI", &format!("PID eq {pid}"), "/NH"])
            .output()
            .map(|out| String::from_utf8_lossy(&out.stdout).contains(&pid.to_string()))
            .unwrap_or(false)
    }

    #[cfg(not(windows))]
    fn process_exists(pid: u32) -> bool {
        std::process::Command::new("kill")
            .args(["-0", &pid.to_string()])
            .status()
            .map(|status| status.success())
            .unwrap_or(false)
    }

    #[cfg(windows)]
    fn force_kill(pid: u32) {
        let _ = std::process::Command::new("taskkill")
            .args(["/PID", &pid.to_string(), "/F"])
            .output();
    }

    #[cfg(not(windows))]
    fn force_kill(pid: u32) {
        let _ = std::process::Command::new("kill")
            .args(["-9", &pid.to_string()])
            .status();
    }
}
