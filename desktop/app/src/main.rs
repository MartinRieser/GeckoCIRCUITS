//! GeckoCIRCUITS desktop shell: spawns the Java engine as a hidden sidecar,
//! waits for its readiness line, then opens the editor window pointed at
//! the engine's local REST API.
//!
//! Debug builds do not spawn the engine — `tauri dev` talks to the Vite dev
//! server and an engine started separately (e.g. `run-gecko.bat`).

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod commands;
#[cfg(not(debug_assertions))]
mod download;
mod window;

use gecko_engine::sidecar::EngineProcess;
use std::cell::Cell;
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};
use tauri::Manager;

const CRASH_LOG_TAIL_LINES: usize = 50;
const CRASH_LOG_TAIL_MAX_BYTES: u64 = 64 * 1024;
const CRASH_LOG_SOURCES: [&str; 2] = ["engine.log", "rest-api.log"];

static PANIC_LOG_DIR: OnceLock<PathBuf> = OnceLock::new();

thread_local! {
    static IN_PANIC_HOOK: Cell<bool> = const { Cell::new(false) };
}

pub struct AppState {
    /// Circuits arriving before the main window exists (startup race with a
    /// second instance / macOS Finder open).
    pub pending_opens: Mutex<Vec<String>>,
    pub log_dir: PathBuf,
    /// Holds the engine process; Drop kills it when the shell exits.
    pub engine: Mutex<Option<EngineProcess>>,
}

fn format_panic_payload(payload: &(dyn std::any::Any + Send)) -> String {
    if let Some(s) = payload.downcast_ref::<&str>() {
        (*s).to_string()
    } else if let Some(s) = payload.downcast_ref::<String>() {
        s.clone()
    } else {
        "<non-string panic payload>".to_string()
    }
}

fn tail_lines_from_file(path: &Path, max_lines: usize) -> Option<Vec<String>> {
    if max_lines == 0 {
        return Some(Vec::new());
    }
    let mut file = std::fs::File::open(path).ok()?;
    let len = file.metadata().ok()?.len();
    let start = len.saturating_sub(CRASH_LOG_TAIL_MAX_BYTES);
    if start > 0 {
        file.seek(SeekFrom::Start(start)).ok()?;
    }
    let mut buf = Vec::new();
    file.read_to_end(&mut buf).ok()?;
    let text = String::from_utf8_lossy(&buf);
    let content = if start > 0 {
        // Drop the potentially truncated leading line when seeking mid-file.
        text.find('\n')
            .map_or(text.as_ref(), |idx| &text[idx + 1..])
    } else {
        text.as_ref()
    };
    let mut lines: Vec<&str> = content.lines().collect();
    if lines.len() > max_lines {
        lines.drain(..lines.len() - max_lines);
    }
    Some(lines.into_iter().map(str::to_owned).collect())
}

fn write_crash_report(
    log_dir: &Path,
    payload: &str,
    location: &str,
    thread_name: &str,
) -> std::io::Result<PathBuf> {
    std::fs::create_dir_all(log_dir)?;
    let elapsed = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default();
    let secs = elapsed.as_secs();
    let millis = elapsed.subsec_millis();
    let pid = std::process::id();
    let report_path = log_dir.join(format!("crash-{secs}-{millis:03}-{pid}.log"));
    let mut file = std::fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&report_path)?;

    writeln!(file, "=== GeckoCIRCUITS Desktop Crash Report ===")?;
    writeln!(file, "timestamp_epoch: {secs}.{millis:03}")?;
    writeln!(file, "pid: {pid}")?;
    writeln!(file, "thread: {thread_name}")?;
    writeln!(file, "location: {location}")?;
    writeln!(file, "payload: {payload}")?;

    for name in CRASH_LOG_SOURCES {
        if let Some(lines) = tail_lines_from_file(&log_dir.join(name), CRASH_LOG_TAIL_LINES) {
            if !lines.is_empty() {
                writeln!(file, "\n--- last {} lines of {name} ---", lines.len())?;
                for line in lines {
                    writeln!(file, "{line}")?;
                }
            }
        }
    }

    let _ = file.flush();
    Ok(report_path)
}

/// Installs a panic hook that writes a crash report (including log tails) to
/// `PANIC_LOG_DIR`. Panics occurring before `PANIC_LOG_DIR` is initialized
/// write crash reports to `std::env::temp_dir()`.
fn install_panic_hook() {
    let default_hook = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |info| {
        let reentrant = IN_PANIC_HOOK.with(|flag| {
            if flag.get() {
                true
            } else {
                flag.set(true);
                false
            }
        });
        if reentrant {
            return;
        }

        struct ResetGuard;
        impl Drop for ResetGuard {
            fn drop(&mut self) {
                IN_PANIC_HOOK.with(|flag| flag.set(false));
            }
        }
        let _reset = ResetGuard;

        let log_dir = PANIC_LOG_DIR
            .get()
            .cloned()
            .unwrap_or_else(std::env::temp_dir);
        let payload = format_panic_payload(info.payload());
        let location = info
            .location()
            .map(|loc| format!("{}:{}:{}", loc.file(), loc.line(), loc.column()))
            .unwrap_or_else(|| "<unknown>".to_string());
        let thread_name = std::thread::current()
            .name()
            .unwrap_or("<unnamed>")
            .to_string();

        let _ = write_crash_report(&log_dir, &payload, &location, &thread_name);
        default_hook(info);
    }));
}

fn main() {
    install_panic_hook();
    tauri::Builder::default()
        .plugin(tauri_plugin_single_instance::init(|app, args, _cwd| {
            let circuits: Vec<String> = args
                .iter()
                .filter(|arg| arg.to_lowercase().ends_with(".ipes"))
                .cloned()
                .collect();
            window::open_file_paths(app, circuits);
            if let Some(existing) = app.get_webview_window("main") {
                let _ = existing.set_focus();
            }
        }))
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_process::init())
        .plugin(tauri_plugin_updater::Builder::new().build())
        .setup(|app| {
            let log_dir = app.path().app_log_dir()?.join("engine");
            std::fs::create_dir_all(&log_dir)?;
            let _ = PANIC_LOG_DIR.set(log_dir.clone());
            app.manage(AppState {
                pending_opens: Mutex::new(Vec::new()),
                log_dir,
                engine: Mutex::new(None),
            });
            window::start(app.handle().clone())
        })
        .invoke_handler(tauri::generate_handler![
            commands::open_logs_folder,
            commands::open_examples_folder,
            commands::open_file_dialog,
            commands::open_native_library_dialog,
            commands::save_file_dialog,
            commands::save_file_direct,
            commands::set_window_title,
            commands::confirm_dialog,
            commands::read_ipes_file,
            commands::log_webview_message,
            commands::stop_engine_for_update
        ])
        .build(tauri::generate_context!())
        .expect("error while building the GeckoCIRCUITS desktop shell")
        .run(|app, event| {
            // macOS: files opened via Finder while the app is running
            #[cfg(target_os = "macos")]
            if let tauri::RunEvent::Opened { urls } = event {
                let paths: Vec<String> = urls
                    .into_iter()
                    .filter_map(|url| url.to_file_path().ok())
                    .map(|path| path.to_string_lossy().into_owned())
                    .collect();
                window::open_file_paths(app, paths);
            }
            #[cfg(not(target_os = "macos"))]
            {
                let _ = (app, event);
            }
        });
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_log_dir(label: &str) -> PathBuf {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!(
            "gecko-desktop-panic-test-{label}-{}-{nanos}",
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn format_panic_payload_handles_str_string_and_other() {
        let static_msg: &str = "boom-str";
        let owned_msg = String::from("boom-string");
        let other = 42_u32;

        assert_eq!(format_panic_payload(&static_msg), "boom-str");
        assert_eq!(format_panic_payload(&owned_msg), "boom-string");
        assert_eq!(format_panic_payload(&other), "<non-string panic payload>");
    }

    #[test]
    fn tail_lines_reads_last_lines_and_handles_missing_files() {
        let dir = temp_log_dir("tail");
        assert!(tail_lines_from_file(&dir.join("missing.log"), 50).is_none());

        let log_path = dir.join("engine.log");
        let body: String = (1..=80).map(|i| format!("line-{i}\n")).collect();
        std::fs::write(&log_path, body).unwrap();

        let tail = tail_lines_from_file(&log_path, 50).unwrap();
        assert_eq!(tail.len(), 50);
        assert_eq!(tail.first().map(String::as_str), Some("line-31"));
        assert_eq!(tail.last().map(String::as_str), Some("line-80"));

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn tail_lines_truncates_large_files_cleanly() {
        let dir = temp_log_dir("large");
        let log_path = dir.join("rest-api.log");
        let padding = "x".repeat(200);
        let body: String = (1..=500).map(|i| format!("{i}:{padding}\n")).collect();
        assert!(body.len() as u64 > CRASH_LOG_TAIL_MAX_BYTES);
        std::fs::write(&log_path, body).unwrap();

        let tail = tail_lines_from_file(&log_path, 5).unwrap();
        assert_eq!(tail.len(), 5);
        assert!(tail[0].starts_with("496:"));
        assert!(tail[4].starts_with("500:"));

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn write_crash_report_includes_metadata_and_log_tails() {
        let dir = temp_log_dir("bundle");
        std::fs::write(dir.join("engine.log"), "eng-1\neng-2\n").unwrap();
        std::fs::write(dir.join("rest-api.log"), "api-1\napi-2\napi-3\n").unwrap();

        let report_path =
            write_crash_report(&dir, "synthetic panic", "src/main.rs:99:5", "worker-1").unwrap();
        let file_name = report_path.file_name().unwrap().to_string_lossy();
        assert!(
            file_name.starts_with("crash-") && file_name.ends_with(".log"),
            "unexpected report filename: {file_name}"
        );

        let content = std::fs::read_to_string(&report_path).unwrap();
        assert!(content.contains("payload: synthetic panic"));
        assert!(content.contains("location: src/main.rs:99:5"));
        assert!(content.contains("thread: worker-1"));
        assert!(content.contains("--- last 2 lines of engine.log ---"));
        assert!(content.contains("eng-2"));
        assert!(content.contains("--- last 3 lines of rest-api.log ---"));
        assert!(content.contains("api-3"));

        let _ = std::fs::remove_dir_all(&dir);
    }
}
