#!/usr/bin/env python3
"""Cross-platform launcher for GeckoCIRCUITS Java MCP server.

Locates a suitable JDK 25 (bundled runtime, JAVA_HOME, ~/.jdks, or PATH)
and starts the shaded gecko-mcp jar over stdio.
"""

import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
_JDK25_VERSION_RE = re.compile(r'version "25([.+-]|\s|"|$)')


def _is_jdk25(java_exe: Path) -> bool:
    if not java_exe.is_file():
        return False
    try:
        proc = subprocess.run(
            [str(java_exe), "-version"],
            capture_output=True,
            text=True,
            timeout=10,
            check=False,
        )
    except OSError:
        return False
    output = f"{proc.stdout}\n{proc.stderr}"
    return bool(_JDK25_VERSION_RE.search(output))


def find_java() -> Path:
    exe_name = "java.exe" if sys.platform == "win32" else "java"

    # 1. Bundled desktop engine runtime
    bundled = REPO_ROOT / "desktop" / "app" / "engine" / "runtime" / "bin" / exe_name
    if _is_jdk25(bundled):
        return bundled

    # 2. GECKO_JDK25_HOME / JAVA_HOME
    for env_var in ("GECKO_JDK25_HOME", "JAVA_HOME"):
        home = os.environ.get(env_var)
        if home:
            for cand in (Path(home) / "bin" / exe_name, Path(home) / "Contents" / "Home" / "bin" / exe_name):
                if _is_jdk25(cand):
                    return cand

    # 3. ~/.jdks
    jdk_home = Path.home() / ".jdks"
    if jdk_home.is_dir():
        for cand in sorted(jdk_home.glob("jdk-25*"), reverse=True):
            for exe in (cand / "bin" / exe_name, cand / "Contents" / "Home" / "bin" / exe_name):
                if _is_jdk25(exe):
                    return exe

    # 4. Program Files on Windows
    if sys.platform == "win32":
        for base_name in ("Program Files/Java", "Program Files/Eclipse Adoptium"):
            base = Path("C:/") / base_name
            if base.is_dir():
                for cand in sorted(base.glob("jdk-25*"), reverse=True):
                    exe = cand / "bin" / "java.exe"
                    if _is_jdk25(exe):
                        return exe

    # 5. Default java on PATH
    resolved = shutil.which("java")
    if resolved and _is_jdk25(Path(resolved)):
        return Path(resolved)

    raise SystemExit("ERROR: JDK 25 java executable not found.")


def find_jar() -> Path:
    candidates: list[Path] = []
    # 1. Bundled in desktop engine
    bundled = REPO_ROOT / "desktop" / "app" / "engine" / "gecko-mcp.jar"
    if bundled.is_file():
        candidates.append(bundled)

    # 2. Target in gecko-mcp module
    target_dir = REPO_ROOT / "backend" / "gecko-mcp" / "target"
    if target_dir.is_dir():
        direct = target_dir / "gecko-mcp.jar"
        if direct.is_file():
            candidates.append(direct)
        for p in target_dir.glob("gecko-mcp-*.jar"):
            if p.is_file():
                candidates.append(p)

    if candidates:
        return max(candidates, key=lambda p: p.stat().st_mtime_ns)

    raise SystemExit("ERROR: gecko-mcp shaded jar not found. Run 'python scripts/desktop/build-engine.py' or 'mvn package -pl backend/gecko-mcp -am'.")


def _prune_stale_shadow_jars(tmp_dir: Path, max_age_seconds: float = 12 * 3600) -> None:
    import time
    now = time.time()
    for stale in tmp_dir.glob("gecko-mcp-run-*.jar"):
        try:
            if now - stale.stat().st_mtime > max_age_seconds:
                stale.unlink(missing_ok=True)
        except OSError:  # ALLOWED: best-effort stale temp jar cleanup
            pass


def _make_shadow_jar(src_jar: Path) -> Path:
    """Copy jar to a per-process shadow file so live rebuilds never corrupt an active JVM."""
    import shutil
    import tempfile
    tmp_dir = Path(tempfile.gettempdir())
    _prune_stale_shadow_jars(tmp_dir)
    mtime_ns = src_jar.stat().st_mtime_ns
    shadow = tmp_dir / f"gecko-mcp-run-{os.getpid()}-{mtime_ns}.jar"
    shutil.copy2(src_jar, shadow)
    return shadow


def main():
    import atexit
    import subprocess
    java = find_java()
    jar = find_jar()
    shadow_jar = _make_shadow_jar(jar)

    def _cleanup():
        try:
            shadow_jar.unlink(missing_ok=True)
        except OSError:  # ALLOWED: best-effort temp jar cleanup at exit
            pass

    atexit.register(_cleanup)
    cmd = [
        str(java),
        "--enable-native-access=ALL-UNNAMED",
        "-Dsun.zip.disableMemoryMapping=true",
        f"-Dgecko.mcp.sourceJar={jar}",
        "-jar",
        str(shadow_jar),
    ] + sys.argv[1:]

    try:
        sys.exit(subprocess.call(cmd))
    finally:
        _cleanup()


if __name__ == "__main__":
    main()
