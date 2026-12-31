@echo off
rem One-shot local desktop build: engine bundle + Tauri installers.
rem Prereqs: JDK 25, Node, Rust (MSVC), tauri CLI (npm i -g @tauri-apps/cli)
setlocal
cd /d "%~dp0..\.."

rem Windows builds must use the MSVC toolchain (CI parity): GNU builds link
rem WebView2Loader.dll dynamically, which no installer ships.
rustup toolchain list 2>nul | findstr /c:"stable-x86_64-pc-windows-msvc" >nul
if %errorlevel% equ 0 (
    set RUSTUP_TOOLCHAIN=stable-x86_64-pc-windows-msvc
) else (
    echo ERROR: Rust MSVC toolchain missing. Run: rustup toolchain install stable-x86_64-pc-windows-msvc
    exit /b 1
)

python scripts\desktop\build-engine.py %*
if errorlevel 1 exit /b 1

set "TAURI_BUILD_ARGS="
set "HAS_SIGNING_KEY="
if defined TAURI_SIGNING_PRIVATE_KEY set "HAS_SIGNING_KEY=1"
if defined TAURI_SIGNING_PRIVATE_KEY_PATH set "HAS_SIGNING_KEY=1"
if not defined HAS_SIGNING_KEY (
    echo TAURI_SIGNING_PRIVATE_KEY / TAURI_SIGNING_PRIVATE_KEY_PATH not set -- building without updater artifacts.
    set "TAURI_BUILD_ARGS=--config {\"bundle\":{\"createUpdaterArtifacts\":false}}"
)
if defined GECKO_TAURI_BUNDLES (
    set "TAURI_BUILD_ARGS=%TAURI_BUILD_ARGS% --bundles %GECKO_TAURI_BUNDLES%"
)

cd desktop\app
where tauri >nul 2>nul
if %errorlevel% equ 0 (
    call tauri build %TAURI_BUILD_ARGS%
    exit /b %errorlevel%
)
where cargo-tauri >nul 2>nul
if %errorlevel% equ 0 (
    cargo tauri build %TAURI_BUILD_ARGS%
    exit /b %errorlevel%
)
call npx @tauri-apps/cli build %TAURI_BUILD_ARGS%
exit /b %errorlevel%
