#!/usr/bin/env python3
"""Unified local CI runner mirroring GitHub Actions workflows.

Supports scoped pre-push verification (--pre-push), working-tree + branch
diff verification (--changed), and full local verification (--full).
"""

from __future__ import annotations

import argparse
import os
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

REPO_ROOT = Path(__file__).resolve().parent.parent
ZERO_OID = "0" * 40
REST_JAR_REL = Path("backend/gecko-rest-api/target/gecko-rest-api.jar")
NPM_NETWORK_ERROR_MARKERS = (
    "ENOTFOUND",
    "EAI_AGAIN",
    "ECONNREFUSED",
    "ETIMEDOUT",
    "ECONNRESET",
    "fetch failed",
    "network",
)


@dataclass(frozen=True)
class CheckPlan:
    """Boolean plan describing which CI check groups should execute."""

    quality: bool
    docs: bool
    frontend: bool
    frontend_audit: bool
    backend: bool
    examples: bool
    desktop: bool


@dataclass(frozen=True)
class PrePushRef:
    """Parsed single line from Git's pre-push hook stdin."""

    local_ref: str
    local_oid: str
    remote_ref: str
    remote_oid: str


@dataclass
class StepResult:
    """Timing and outcome of a single executed check step."""

    name: str
    status: str  # PASS, FAIL, WARN, SKIP
    duration_s: float
    detail: str = ""


def _normalize_path(path: str) -> str:
    return path.replace("\\", "/").lstrip("./")


def is_doc_file(path: str) -> bool:
    """Return True when a path matches ci.yml's docs paths-ignore rules."""
    norm = _normalize_path(path)
    return norm.startswith("docs/") or norm.endswith(".md")


def _matches_any_prefix_or_exact(norm: str, prefixes: tuple[str, ...], exact: tuple[str, ...]) -> bool:
    if norm in exact:
        return True
    return any(norm.startswith(prefix) for prefix in prefixes)


def compute_plan(
    changed_files: list[str] | None,
    *,
    force_full: bool = False,
    skip_examples: bool = False,
    skip_desktop: bool = False,
    skip_audit: bool = False,
) -> CheckPlan:
    """Select CI checks based on changed repository paths."""
    if force_full or changed_files is None:
        return CheckPlan(
            quality=True,
            docs=True,
            frontend=True,
            frontend_audit=not skip_audit,
            backend=True,
            examples=not skip_examples,
            desktop=not skip_desktop,
        )

    normalized = [_normalize_path(p) for p in changed_files if p.strip()]
    triggers_ci = any(not is_doc_file(p) for p in normalized)

    docs = any(
        _matches_any_prefix_or_exact(
            p,
            ("docs/",),
            (
                "mkdocs.yml",
                "scripts/check-docs.py",
                ".github/workflows/docs.yml",
                ".github/workflows/docs-check.yml",
            ),
        )
        for p in normalized
    )

    frontend = any(
        _matches_any_prefix_or_exact(
            p,
            ("frontend/", "backend/", "examples/"),
            (
                "docs/resources/changelog.md",
                ".github/workflows/ci.yml",
                ".github/workflows/desktop.yml",
            ),
        )
        for p in normalized
    )

    backend = any(
        _matches_any_prefix_or_exact(
            p,
            ("backend/", ".mvn/", "examples/", "docs/tutorials/"),
            (
                "pom.xml",
                ".github/workflows/ci.yml",
                ".github/workflows/desktop.yml",
            ),
        )
        for p in normalized
    )

    examples = (not skip_examples) and any(
        _matches_any_prefix_or_exact(
            p,
            ("backend/", "examples/"),
            (
                "pom.xml",
                "frontend/src/model/examples.ts",
                "scripts/verify-examples.py",
                ".github/workflows/ci.yml",
            ),
        )
        for p in normalized
    )

    desktop = (not skip_desktop) and any(
        _matches_any_prefix_or_exact(
            p,
            ("desktop/",),
            (".github/workflows/desktop.yml",),
        )
        for p in normalized
    )

    return CheckPlan(
        quality=triggers_ci,
        docs=docs,
        frontend=frontend,
        frontend_audit=frontend and not skip_audit,
        backend=backend,
        examples=examples,
        desktop=desktop,
    )


def parse_pre_push_refs(stdin_text: str) -> list[PrePushRef]:
    """Parse Git pre-push hook stdin lines."""
    refs: list[PrePushRef] = []
    for raw_line in stdin_text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        parts = line.split()
        if len(parts) < 4:
            continue
        refs.append(PrePushRef(parts[0], parts[1], parts[2], parts[3]))
    return refs


def is_npm_audit_network_error(output: str) -> bool:
    """Return True if npm audit failed due to network/registry connectivity."""
    lowered = output.lower()
    return any(marker.lower() in lowered for marker in NPM_NETWORK_ERROR_MARKERS)


def _run_git(args: Sequence[str], *, check: bool = False) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", *args],
        cwd=REPO_ROOT,
        text=True,
        capture_output=True,
        encoding="utf-8",
        errors="replace",
        check=check,
    )


def _has_commit(oid: str) -> bool:
    res = _run_git(["cat-file", "-e", f"{oid}^{{commit}}"])
    return res.returncode == 0


def _merge_base_with_main(target_oid: str) -> str | None:
    for candidate in ("origin/main", "main"):
        res = _run_git(["merge-base", target_oid, candidate])
        if res.returncode == 0 and res.stdout.strip():
            return res.stdout.strip()
    return None


def _diff_names(rev_range: str) -> list[str] | None:
    res = _run_git(["diff", "--name-only", rev_range])
    if res.returncode != 0:
        return None
    return [line.strip() for line in res.stdout.splitlines() if line.strip()]


def collect_pre_push_changes(refs: list[PrePushRef]) -> tuple[list[str] | None, bool, bool]:
    """Return (changed_files, force_full, is_delete_only) for pre-push refs."""
    if not refs:
        return [], False, True

    live_refs = [ref for ref in refs if ref.local_oid != ZERO_OID]
    if not live_refs:
        return [], False, True

    if any(ref.remote_ref.startswith("refs/tags/v") or ref.local_ref.startswith("refs/tags/v") for ref in live_refs):
        return None, True, False

    changed: set[str] = set()
    for ref in live_refs:
        if ref.remote_oid != ZERO_OID and _has_commit(ref.remote_oid):
            names = _diff_names(f"{ref.remote_oid}..{ref.local_oid}")
            if names is None:
                return None, True, False
            changed.update(names)
        else:
            base = _merge_base_with_main(ref.local_oid)
            if base is None:
                return None, True, False
            if base == ref.local_oid:
                continue
            names = _diff_names(f"{base}..{ref.local_oid}")
            if names is None:
                return None, True, False
            changed.update(names)

    return sorted(changed), False, False


def collect_local_changes() -> list[str] | None:
    """Collect staged, unstaged, untracked, and branch-diff files vs main."""
    changed: set[str] = set()

    for cmd in (
        ["diff", "--name-only", "--diff-filter=ACMRT"],
        ["diff", "--cached", "--name-only", "--diff-filter=ACMRT"],
        ["ls-files", "--others", "--exclude-standard"],
    ):
        res = _run_git(cmd)
        if res.returncode == 0:
            changed.update(line.strip() for line in res.stdout.splitlines() if line.strip())

    base = _merge_base_with_main("HEAD")
    if base is not None:
        branch_names = _diff_names(f"{base}..HEAD")
        if branch_names is not None:
            changed.update(branch_names)
    elif not changed:
        return None

    return sorted(changed)


def _resolve_tool(*candidates: str) -> str | None:
    for name in candidates:
        found = shutil.which(name)
        if found:
            return found
    return None


def _is_jar_locked(jar_path: Path) -> bool:
    if not jar_path.is_file():
        return False
    probe = jar_path.with_name(jar_path.name + ".locktest")
    try:
        os.rename(jar_path, probe)
        os.rename(probe, jar_path)
        return False
    except OSError:
        return True


def _run_cmd(cmd: Sequence[str], *, cwd: Path = REPO_ROOT, capture: bool = False) -> subprocess.CompletedProcess[str]:
    print(f"    $ {' '.join(str(part) for part in cmd)}", flush=True)
    return subprocess.run(
        list(cmd),
        cwd=cwd,
        text=True,
        capture_output=capture,
        encoding="utf-8",
        errors="replace",
    )


def _terminate_process_tree(proc: subprocess.Popen[str]) -> None:
    if proc.poll() is not None:
        return
    if os.name == "nt":
        subprocess.run(
            ["taskkill", "/PID", str(proc.pid), "/T", "/F"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        try:
            proc.wait(timeout=10)
        except subprocess.TimeoutExpired:
            proc.kill()
    else:
        try:
            os.killpg(os.getpgid(proc.pid), signal.SIGTERM)
        except ProcessLookupError:
            return
        try:
            proc.wait(timeout=10)
        except subprocess.TimeoutExpired:
            try:
                os.killpg(os.getpgid(proc.pid), signal.SIGKILL)
            except ProcessLookupError:
                return


def _wait_for_catalog(base_url: str, proc: subprocess.Popen[str], timeout_s: int = 60) -> None:
    url = f"{base_url.rstrip('/')}/gecko/api/v1/circuits/catalog"
    deadline = time.monotonic() + timeout_s
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            raise RuntimeError(f"Temporary REST server exited early with code {proc.returncode}")
        try:
            with urllib.request.urlopen(url, timeout=2) as resp:
                if resp.status == 200:
                    return
        except (urllib.error.URLError, TimeoutError, OSError):
            time.sleep(0.5)
    raise RuntimeError(f"Temporary REST server did not become ready at {url} within {timeout_s}s")


def _print_plan(plan: CheckPlan, changed_files: list[str] | None, *, force_full: bool) -> None:
    scope = "FULL" if force_full or changed_files is None else f"{len(changed_files)} changed file(s)"
    selected = [
        name
        for name, enabled in (
            ("quality", plan.quality),
            ("docs", plan.docs),
            ("frontend", plan.frontend),
            ("frontend-audit", plan.frontend_audit),
            ("backend", plan.backend),
            ("examples", plan.examples),
            ("desktop", plan.desktop),
        )
        if enabled
    ]
    print(f"[check-ci] Scope: {scope}")
    print(f"[check-ci] Selected checks: {', '.join(selected) if selected else '(none)'}", flush=True)


def _print_summary(results: list[StepResult]) -> None:
    if not results:
        return
    print("\n[check-ci] Summary:")
    for res in results:
        suffix = f" ({res.detail})" if res.detail else ""
        print(f"  [{res.status:<4}] {res.name:<22} {res.duration_s:6.1f}s{suffix}")


def _record(results: list[StepResult], name: str, status: str, start: float, detail: str = "") -> None:
    results.append(StepResult(name=name, status=status, duration_s=time.monotonic() - start, detail=detail))


def execute_plan(
    plan: CheckPlan,
    *,
    force_full: bool,
    strict_audit: bool,
    base_url: str,
    example_port: int,
) -> int:
    """Execute the selected check groups in fast-fail order."""
    results: list[StepResult] = []
    jar_path = REPO_ROOT / REST_JAR_REL
    jar_locked = False

    def fail_and_return(code: int = 1) -> int:
        _print_summary(results)
        return code

    # 1. Deterministic quality audit (fast-fail)
    if plan.quality:
        start = time.monotonic()
        print("\n==> [quality] Deterministic quality audit (ratchet against baseline)", flush=True)
        res = _run_cmd(
            [
                sys.executable,
                "scripts/quality-audit.py",
                "--baseline",
                "quality/baseline.json",
                "--fail-on",
                "medium",
                "--output",
                "quality/audit-report.json",
            ]
        )
        if res.returncode != 0:
            _record(results, "quality", "FAIL", start, f"exit {res.returncode}")
            return fail_and_return(res.returncode)
        _record(results, "quality", "PASS", start)

    # 2. Docs check (+ strict mkdocs build when installed)
    if plan.docs:
        start = time.monotonic()
        print("\n==> [docs] MkDocs nav and relative link check", flush=True)
        res = _run_cmd([sys.executable, "scripts/check-docs.py", "--fail-on", "all"])
        if res.returncode != 0:
            _record(results, "docs", "FAIL", start, f"check-docs exit {res.returncode}")
            return fail_and_return(res.returncode)
        mkdocs = _resolve_tool("mkdocs")
        if mkdocs:
            with tempfile.TemporaryDirectory(prefix="gecko-mkdocs-") as tmp_site:
                build_res = _run_cmd([mkdocs, "build", "--strict", "-d", tmp_site])
                if build_res.returncode != 0:
                    _record(results, "docs", "FAIL", start, f"mkdocs exit {build_res.returncode}")
                    return fail_and_return(build_res.returncode)
            _record(results, "docs", "PASS", start)
        else:
            print("    [SKIP] mkdocs not installed; skipping strict site build.", flush=True)
            _record(results, "docs", "PASS", start, "check-docs only")

    # 3. Desktop rustfmt (fast-fail before heavy frontend/backend steps)
    cargo = _resolve_tool("cargo") if plan.desktop else None
    if plan.desktop:
        start = time.monotonic()
        print("\n==> [desktop-fmt] Rust formatting check", flush=True)
        if not cargo:
            if not force_full:
                print("    [FAIL] cargo not found on PATH, but desktop files changed.", flush=True)
                _record(results, "desktop-fmt", "FAIL", start, "cargo missing")
                return fail_and_return(1)
            print("    [SKIP] cargo not found on PATH; skipping desktop Rust checks.", flush=True)
            _record(results, "desktop-fmt", "SKIP", start, "cargo missing")
        else:
            res = _run_cmd([cargo, "fmt", "--check"], cwd=REPO_ROOT / "desktop")
            if res.returncode != 0:
                _record(results, "desktop-fmt", "FAIL", start, "run `cargo fmt` in desktop/")
                return fail_and_return(res.returncode)
            _record(results, "desktop-fmt", "PASS", start)

    # 4 & 5. Frontend lint, coverage, build, and audit
    if plan.frontend:
        npm = _resolve_tool("npm.cmd", "npm") if os.name == "nt" else _resolve_tool("npm")
        if not npm:
            start = time.monotonic()
            print("    [FAIL] npm not found on PATH.", flush=True)
            _record(results, "frontend-lint", "FAIL", start, "npm missing")
            return fail_and_return(1)

        start = time.monotonic()
        print("\n==> [frontend-lint] ESLint", flush=True)
        res = _run_cmd([npm, "--prefix", "frontend", "run", "lint"])
        if res.returncode != 0:
            _record(results, "frontend-lint", "FAIL", start, f"exit {res.returncode}")
            return fail_and_return(res.returncode)
        _record(results, "frontend-lint", "PASS", start)

        start = time.monotonic()
        print("\n==> [frontend-test] Typecheck, Vitest & coverage thresholds", flush=True)
        res = _run_cmd([npm, "--prefix", "frontend", "run", "test:coverage"])
        if res.returncode != 0:
            _record(results, "frontend-test", "FAIL", start, f"exit {res.returncode}")
            return fail_and_return(res.returncode)
        _record(results, "frontend-test", "PASS", start)

        start = time.monotonic()
        print("\n==> [frontend-build] Production build", flush=True)
        res = _run_cmd([npm, "--prefix", "frontend", "run", "build"])
        if res.returncode != 0:
            _record(results, "frontend-build", "FAIL", start, f"exit {res.returncode}")
            return fail_and_return(res.returncode)
        _record(results, "frontend-build", "PASS", start)

        if plan.frontend_audit:
            start = time.monotonic()
            print("\n==> [frontend-audit] npm audit --audit-level=high", flush=True)
            res = _run_cmd([npm, "--prefix", "frontend", "audit", "--audit-level=high"], capture=True)
            combined = (res.stdout or "") + (res.stderr or "")
            if res.returncode != 0:
                if not strict_audit and is_npm_audit_network_error(combined):
                    print("    [WARN] npm audit unreachable (offline/registry error); continuing.", flush=True)
                    _record(results, "frontend-audit", "WARN", start, "offline")
                else:
                    if combined.strip():
                        print(combined, end="" if combined.endswith("\n") else "\n", flush=True)
                    _record(results, "frontend-audit", "FAIL", start, f"exit {res.returncode}")
                    return fail_and_return(res.returncode)
            else:
                _record(results, "frontend-audit", "PASS", start)

    # 6. Desktop Rust checks (clippy, unit tests, compile check)
    if plan.desktop and cargo:
        start = time.monotonic()
        print("\n==> [desktop-rust] clippy, unit tests & tauri_build check", flush=True)
        engine_dir = REPO_ROOT / "desktop" / "app" / "engine"
        version_stub = engine_dir / "VERSION"
        created_engine_dir = False
        created_stub = False
        try:
            if not engine_dir.exists():
                engine_dir.mkdir(parents=True, exist_ok=True)
                created_engine_dir = True
                version_stub.write_text("compile-check-stub\n", encoding="utf-8")
                created_stub = True
            for cmd in (
                [cargo, "clippy", "--workspace", "--", "-D", "warnings"],
                [cargo, "test", "-p", "gecko-engine"],
                [cargo, "check", "-p", "gecko-desktop"],
            ):
                res = _run_cmd(cmd, cwd=REPO_ROOT / "desktop")
                if res.returncode != 0:
                    _record(results, "desktop-rust", "FAIL", start, f"exit {res.returncode}")
                    return fail_and_return(res.returncode)
            _record(results, "desktop-rust", "PASS", start)
        finally:
            if created_stub and version_stub.exists():
                version_stub.unlink()
            if created_engine_dir and engine_dir.exists():
                shutil.rmtree(engine_dir, ignore_errors=True)

    # 7. Backend Maven verify (with Windows JAR-lock guard)
    mvn = _resolve_tool("mvn.cmd", "mvn") if os.name == "nt" else _resolve_tool("mvn")
    if plan.backend:
        start = time.monotonic()
        print("\n==> [backend] Engine, MCP & REST API verification (tests + JaCoCo + ITs)", flush=True)
        if not mvn:
            print("    [FAIL] mvn not found on PATH.", flush=True)
            _record(results, "backend", "FAIL", start, "mvn missing")
            return fail_and_return(1)

        jar_locked = _is_jar_locked(jar_path)
        if not jar_locked:
            res = _run_cmd(
                [
                    mvn,
                    "verify",
                    "--no-transfer-progress",
                    "-pl",
                    "backend/gecko-simulation-core,backend/gecko-mcp,backend/gecko-rest-api",
                    "-am",
                ]
            )
            if res.returncode != 0:
                _record(results, "backend", "FAIL", start, f"exit {res.returncode}")
                return fail_and_return(res.returncode)
            _record(results, "backend", "PASS", start)
        else:
            print(
                "    [WARN] backend/gecko-rest-api/target/gecko-rest-api.jar is locked by a running local server; "
                "verifying core+mcp and running rest-api tests + JaCoCo check without repackaging.",
                flush=True,
            )
            res_core_mcp = _run_cmd(
                [
                    mvn,
                    "verify",
                    "--no-transfer-progress",
                    "-pl",
                    "backend/gecko-simulation-core,backend/gecko-mcp",
                    "-am",
                ]
            )
            if res_core_mcp.returncode != 0:
                _record(results, "backend", "FAIL", start, f"core/mcp exit {res_core_mcp.returncode}")
                return fail_and_return(res_core_mcp.returncode)
            res_install = _run_cmd(
                [
                    mvn,
                    "install",
                    "-pl",
                    "backend/gecko-simulation-core",
                    "-DskipTests",
                    "-Djacoco.skip=true",
                    "--no-transfer-progress",
                ]
            )
            if res_install.returncode != 0:
                _record(results, "backend", "FAIL", start, f"core install exit {res_install.returncode}")
                return fail_and_return(res_install.returncode)
            res_rest = _run_cmd(
                [
                    mvn,
                    "test",
                    "jacoco:report@report",
                    "jacoco:check@check",
                    "--no-transfer-progress",
                    "-pl",
                    "backend/gecko-rest-api",
                ]
            )
            if res_rest.returncode != 0:
                _record(results, "backend", "FAIL", start, f"rest-api exit {res_rest.returncode}")
                return fail_and_return(res_rest.returncode)
            _record(results, "backend", "WARN", start, "rest-api jar locked; skipped repackage")

    # 8. Bundled examples verification against REST engine
    if plan.examples:
        start = time.monotonic()
        print("\n==> [examples] Verify all bundled examples against REST engine", flush=True)
        if base_url:
            res = _run_cmd([sys.executable, "scripts/verify-examples.py", "--base-url", base_url])
            if res.returncode != 0:
                _record(results, "examples", "FAIL", start, f"exit {res.returncode}")
                return fail_and_return(res.returncode)
            _record(results, "examples", "PASS", start)
        else:
            if not jar_locked and jar_path.is_file():
                java = _resolve_tool("java.exe", "java") if os.name == "nt" else _resolve_tool("java")
                if not java:
                    print("    [FAIL] java not found on PATH.", flush=True)
                    _record(results, "examples", "FAIL", start, "java missing")
                    return fail_and_return(1)
                server_cmd = [java, "-jar", str(jar_path), f"--server.port={example_port}"]
            else:
                if not mvn:
                    print("    [FAIL] mvn not found on PATH for spring-boot:run fallback.", flush=True)
                    _record(results, "examples", "FAIL", start, "mvn missing")
                    return fail_and_return(1)
                install_res = _run_cmd(
                    [
                        mvn,
                        "install",
                        "-pl",
                        "backend/gecko-simulation-core",
                        "-DskipTests",
                        "-Djacoco.skip=true",
                        "--no-transfer-progress",
                    ]
                )
                if install_res.returncode != 0:
                    _record(results, "examples", "FAIL", start, f"core install exit {install_res.returncode}")
                    return fail_and_return(install_res.returncode)
                server_cmd = [
                    mvn,
                    "-pl",
                    "backend/gecko-rest-api",
                    "spring-boot:run",
                    f"-Dspring-boot.run.arguments=--server.port={example_port}",
                    "--no-transfer-progress",
                ]

            target_url = f"http://127.0.0.1:{example_port}"
            print(f"    Starting temporary REST server on {target_url}: {' '.join(server_cmd)}", flush=True)
            if os.name != "nt":
                proc = subprocess.Popen(
                    server_cmd,
                    cwd=REPO_ROOT,
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                    text=True,
                    start_new_session=True,
                )
            else:
                proc = subprocess.Popen(
                    server_cmd,
                    cwd=REPO_ROOT,
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                    text=True,
                )
            try:
                _wait_for_catalog(target_url, proc, timeout_s=60)
                res = _run_cmd([sys.executable, "scripts/verify-examples.py", "--base-url", target_url])
                if res.returncode != 0:
                    _record(results, "examples", "FAIL", start, f"exit {res.returncode}")
                    return fail_and_return(res.returncode)
                _record(results, "examples", "PASS", start)
            except RuntimeError as exc:
                print(f"    [FAIL] {exc}", flush=True)
                _record(results, "examples", "FAIL", start, str(exc))
                return fail_and_return(1)
            finally:
                _terminate_process_tree(proc)

    _print_summary(results)
    print("\n[check-ci] All selected checks PASSED.", flush=True)
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Run GeckoCIRCUITS GitHub Actions checks locally.")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument(
        "--pre-push",
        action="store_true",
        help="Read Git pre-push hook lines from stdin and run matching checks.",
    )
    mode.add_argument(
        "--changed",
        action="store_true",
        help="Inspect staged, unstaged, untracked, and branch diff files vs main.",
    )
    mode.add_argument(
        "--full",
        action="store_true",
        help="Run all CI checks unconditionally (default).",
    )
    parser.add_argument("--skip-examples", action="store_true", help="Skip headless verify-examples.py run.")
    parser.add_argument("--skip-desktop", action="store_true", help="Skip desktop Rust checks.")
    parser.add_argument("--skip-audit", action="store_true", help="Skip npm audit --audit-level=high.")
    parser.add_argument("--strict-audit", action="store_true", help="Fail even if npm audit cannot reach registry.")
    parser.add_argument("--base-url", default="", help="Existing REST server base URL for verify-examples.py.")
    parser.add_argument("--example-port", type=int, default=18085, help="Ephemeral port for temporary REST server.")
    parser.add_argument("--dry-run", action="store_true", help="Print selected checks and exit 0 without running.")
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    changed_files: list[str] | None = None
    force_full = True

    if args.pre_push:
        status_res = _run_git(["status", "--porcelain"])
        if status_res.returncode == 0 and status_res.stdout.strip():
            print(
                "[check-ci] WARNING: Working tree has uncommitted changes; checks run against working tree files.",
                flush=True,
            )
        refs = parse_pre_push_refs(sys.stdin.read())
        changed_files, force_full, is_delete_only = collect_pre_push_changes(refs)
        if is_delete_only:
            print("[check-ci] Delete-only push detected; skipping checks.", flush=True)
            return 0
    elif args.changed:
        changed_files = collect_local_changes()
        force_full = changed_files is None

    plan = compute_plan(
        changed_files,
        force_full=force_full,
        skip_examples=args.skip_examples,
        skip_desktop=args.skip_desktop,
        skip_audit=args.skip_audit,
    )
    _print_plan(plan, changed_files, force_full=force_full)

    if args.dry_run:
        return 0

    if not any((plan.quality, plan.docs, plan.frontend, plan.backend, plan.examples, plan.desktop)):
        print("[check-ci] No CI checks apply to the changed files.", flush=True)
        return 0

    return execute_plan(
        plan,
        force_full=force_full,
        strict_audit=args.strict_audit,
        base_url=args.base_url,
        example_port=args.example_port,
    )


if __name__ == "__main__":
    raise SystemExit(main())
