//! Commands exposed to the webview. All logic lives in `gecko-engine`;
//! this file only wires it to Tauri (dialogs, webview, managed state).

use gecko_engine::circuit_files;
use gecko_engine::sanitize::sanitize_filename;
use std::path::Path;
use tauri::AppHandle;
use tauri::Manager;
use tauri::State;
use tauri_plugin_dialog::{DialogExt, MessageDialogButtons};

use crate::AppState;

/// Opens the folder holding the engine logs.
#[tauri::command]
pub fn open_logs_folder(app: AppHandle) -> Result<(), String> {
    use tauri_plugin_opener::OpenerExt;
    let state: State<AppState> = app.state();
    let dir = state.log_dir.clone();
    if !dir.is_dir() {
        std::fs::create_dir_all(&dir).map_err(|error| error.to_string())?;
    }
    app.opener()
        .open_path(dir.to_string_lossy(), None::<&str>)
        .map_err(|error| error.to_string())
}

/// Opens the examples folder in the OS file manager.
#[tauri::command]
pub fn open_examples_folder(app: AppHandle) -> Result<(), String> {
    use tauri_plugin_opener::OpenerExt;
    let candidates = [
        app.path()
            .home_dir()
            .map(|d| d.join(".geckocircuits").join("examples"))
            .ok(),
        std::env::current_dir().map(|d| d.join("examples")).ok(),
        std::env::current_dir()
            .map(|d| d.join("..").join("..").join("examples"))
            .ok(),
        app.path().resource_dir().map(|d| d.join("examples")).ok(),
        app.path()
            .resource_dir()
            .map(|d| d.join("_up_").join("_up_").join("examples"))
            .ok(),
    ];

    for candidate in candidates.into_iter().flatten() {
        if candidate.is_dir() {
            return app
                .opener()
                .open_path(candidate.to_string_lossy(), None::<&str>)
                .map_err(|error| error.to_string());
        }
    }

    if let Ok(cwd) = std::env::current_dir() {
        return app
            .opener()
            .open_path(cwd.to_string_lossy(), None::<&str>)
            .map_err(|error| error.to_string());
    }

    Err("Examples folder not found".to_string())
}

/// Logs messages from webview to webview.log.
#[tauri::command]
pub fn log_webview_message(app: AppHandle, level: String, message: String) {
    let state: State<AppState> = app.state();
    let log_file = state.log_dir.join("webview.log");
    use std::io::Write;
    if let Ok(mut f) = std::fs::OpenOptions::new()
        .create(true)
        .append(true)
        .open(log_file)
    {
        let _ = writeln!(f, "[{level}] {message}");
    }
}

/// Sets the native window title.
#[tauri::command]
pub fn set_window_title(app: AppHandle, title: String) -> Result<(), String> {
    if let Some(window) = app.get_webview_window("main") {
        window
            .set_title(&title)
            .map_err(|error| error.to_string())?;
    }
    Ok(())
}

/// Native confirmation dialog returning true for OK/Yes, false for Cancel/No.
#[tauri::command]
pub async fn confirm_dialog(
    app: AppHandle,
    title: Option<String>,
    message: String,
) -> Result<bool, String> {
    let mut builder = if let Some(window) = app.get_webview_window("main") {
        app.dialog().message(&message).parent(&window)
    } else {
        app.dialog().message(&message)
    };
    if let Some(ref t) = title {
        builder = builder.title(t);
    }
    builder = builder.buttons(MessageDialogButtons::OkCancel);
    let (tx, rx) = tokio::sync::oneshot::channel();
    builder.show(move |res| {
        let _ = tx.send(res);
    });
    rx.await.map_err(|e| e.to_string())
}

/// Native open file dialog for selecting an existing `.ipes` or `.txt` circuit.
/// Pre-focuses the dialog on current file's directory if provided, or Documents folder.
/// Returns the opened file payload, or None on cancel.
#[tauri::command]
pub async fn open_file_dialog(
    app: AppHandle,
    current_path: Option<String>,
) -> Result<Option<circuit_files::OpenIpesFile>, String> {
    let mut builder = if let Some(window) = app.get_webview_window("main") {
        app.dialog().file().set_parent(&window)
    } else {
        app.dialog().file()
    };
    let mut dir_set = false;
    if let Some(ref p) = current_path {
        let path = Path::new(p);
        if let Some(parent) = path.parent() {
            if parent.is_dir() {
                builder = builder.set_directory(parent);
                dir_set = true;
            }
        }
    }
    if !dir_set {
        if let Ok(doc_dir) = app.path().document_dir() {
            if doc_dir.is_dir() {
                builder = builder.set_directory(doc_dir);
            }
        }
    }
    let (tx, rx) = tokio::sync::oneshot::channel();
    builder
        .add_filter("GeckoCIRCUITS Circuit (*.ipes, *.txt)", &["ipes", "txt"])
        .add_filter("All Files (*.*)", &["*"])
        .pick_file(move |res| {
            let _ = tx.send(res);
        });
    let target = rx.await.map_err(|error| error.to_string())?;
    let Some(path) = target else {
        return Ok(None);
    };
    let path = path.into_path().map_err(|error| error.to_string())?;
    let open_file = circuit_files::load_ipes_file(&path.to_string_lossy())?;
    Ok(Some(open_file))
}

/// Direct save overwriting an existing file without opening a dialog.
#[tauri::command]
pub fn save_file_direct(path: String, base64: String) -> Result<(), String> {
    let bytes = circuit_files::decode(&base64)?;
    std::fs::write(&path, bytes).map_err(|error| error.to_string())?;
    Ok(())
}

/// Native save dialog + file write for `.ipes` downloads.
/// Pre-focuses the dialog on current file's directory if provided, or Documents folder.
/// Auto-appends `.ipes` if user omitted extension.
/// Returns the chosen path, or None on cancel.
#[tauri::command]
pub async fn save_file_dialog(
    app: AppHandle,
    base64: String,
    suggested_name: String,
    current_path: Option<String>,
) -> Result<Option<String>, String> {
    let bytes = circuit_files::decode(&base64)?;
    let suggested = sanitize_filename(&suggested_name);
    let mut builder = if let Some(window) = app.get_webview_window("main") {
        app.dialog().file().set_parent(&window)
    } else {
        app.dialog().file()
    };
    builder = builder.set_file_name(&suggested);
    let mut dir_set = false;
    if let Some(ref p) = current_path {
        let path = Path::new(p);
        if let Some(parent) = path.parent() {
            if parent.is_dir() {
                builder = builder.set_directory(parent);
                dir_set = true;
            }
        }
    }
    if !dir_set {
        if let Ok(doc_dir) = app.path().document_dir() {
            if doc_dir.is_dir() {
                builder = builder.set_directory(doc_dir);
            }
        }
    }
    let (tx, rx) = tokio::sync::oneshot::channel();
    builder
        .add_filter("GeckoCIRCUITS Circuit (*.ipes)", &["ipes"])
        .add_filter("All Files (*.*)", &["*"])
        .save_file(move |res| {
            let _ = tx.send(res);
        });
    let target = rx.await.map_err(|error| error.to_string())?;
    let Some(path) = target else {
        return Ok(None);
    };
    let mut path = path.into_path().map_err(|error| error.to_string())?;
    if path.extension().is_none() {
        path.set_extension("ipes");
    }
    std::fs::write(&path, bytes).map_err(|error| error.to_string())?;
    Ok(Some(path.to_string_lossy().into_owned()))
}

/// Native open dialog for NativeC shared libraries (.dll / .so / .dylib).
/// Pre-focuses the dialog on the open circuit's directory when available and
/// returns the file name, full disk path, and base64 bytes.
#[tauri::command]
pub async fn open_native_library_dialog(
    app: AppHandle,
    current_path: Option<String>,
) -> Result<Option<circuit_files::OpenIpesFile>, String> {
    let mut builder = if let Some(window) = app.get_webview_window("main") {
        app.dialog().file().set_parent(&window)
    } else {
        app.dialog().file()
    };
    let mut dir_set = false;
    if let Some(ref p) = current_path {
        let path = Path::new(p);
        if let Some(parent) = path.parent() {
            if parent.is_dir() {
                builder = builder.set_directory(parent);
                dir_set = true;
            }
        }
    }
    if !dir_set {
        if let Ok(doc_dir) = app.path().document_dir() {
            if doc_dir.is_dir() {
                builder = builder.set_directory(doc_dir);
            }
        }
    }
    let (tx, rx) = tokio::sync::oneshot::channel();
    builder
        .add_filter(
            "Shared Library (*.dll, *.so, *.dylib)",
            &["dll", "so", "dylib"],
        )
        .add_filter("All Files (*.*)", &["*"])
        .pick_file(move |res| {
            let _ = tx.send(res);
        });
    let target = rx.await.map_err(|error| error.to_string())?;
    let Some(path) = target else {
        return Ok(None);
    };
    let path = path.into_path().map_err(|error| error.to_string())?;
    let name = path
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_else(|| "library.dll".to_string());
    let bytes = std::fs::read(&path).map_err(|error| error.to_string())?;
    Ok(Some(circuit_files::OpenIpesFile {
        name,
        path: path.to_string_lossy().into_owned(),
        base64: circuit_files::encode(&bytes),
    }))
}

/// Reads a circuit the OS handed to the app (double-click, "Open with",
/// second-launch argument). Restricted to existing `.ipes` or `.txt` files.
#[tauri::command]
pub fn read_ipes_file(path: String) -> Result<circuit_files::OpenIpesFile, String> {
    circuit_files::load_ipes_file(&path)
}

/// Collects `.ipes` paths from process arguments (double-click launches).
pub fn ipes_paths_from_args() -> Vec<String> {
    circuit_files::filter_ipes_args(std::env::args())
}

/// Stops the spawned Java simulation engine before applying an in-app update
/// so Windows installers never fail on locked `java.exe` / JAR files.
#[tauri::command]
pub fn stop_engine_for_update(app: AppHandle) -> Result<(), String> {
    let state: State<AppState> = app.state();
    let mut guard = state
        .engine
        .lock()
        .map_err(|_| "failed to lock engine state".to_string())?;
    let _ = guard.take();
    Ok(())
}
