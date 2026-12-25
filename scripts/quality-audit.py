#!/usr/bin/env python3
"""Deterministic quality audit for GeckoCIRCUITS.

Scans source trees for machine-verifiable quality signals (unfinished markers,
empty catches, type escapes, lint suppressions) and enforces a ratchet against
a checked-in baseline so new findings fail CI while existing debt is triaged.
"""

from __future__ import annotations

import argparse
import fnmatch
import hashlib
import json
import re
import sys
from dataclasses import asdict, dataclass
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
SEVERITY_ORDER = {"low": 1, "medium": 2, "high": 3, "critical": 4}
DEFAULT_FAIL_ON = "high"

SCAN_ROOTS = ("backend", "frontend/src", "frontend/test", "geckopy", "scripts", "tests", "desktop")
EXTENSION_LANGUAGE = {
    ".java": "java",
    ".ts": "ts",
    ".tsx": "ts",
    ".py": "python",
    ".rs": "rust",
}
SKIP_DIR_NAMES = {
    "node_modules",
    "dist",
    "target",
    ".git",
    "__pycache__",
    "site",
    "coverage",
    ".vite",
    "gen",
    "build",
    ".devtools",
    "scratch",
    "logs",
    ".mypy_cache",
    ".pytest_cache",
}
SKIP_RELATIVE_PATHS = {"scripts/quality-audit.py"}
ALLOWED_COMMENT_RE = re.compile(r"(?://|/\*|#)\s*ALLOWED:\s*(?!\s*(?:\*/|$))\S")
EMPTY_JS_JAVA_BODY = r"\{(?:\s|//[^\n]*|/\*(?:[^*]|\*(?!/))*\*/)*\}"


@dataclass(frozen=True)
class Pattern:
    kind: str
    severity: str
    languages: tuple[str, ...]
    regex: re.Pattern[str]
    message: str


@dataclass
class Finding:
    id: str
    kind: str
    severity: str
    language: str
    path: str
    line: int
    snippet: str
    message: str
    status: str = "new"

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


def _pattern(
    kind: str,
    severity: str,
    languages: tuple[str, ...],
    regex: str,
    message: str,
    flags: int = 0,
) -> Pattern:
    return Pattern(kind, severity, languages, re.compile(regex, flags), message)


PATTERNS: tuple[Pattern, ...] = (
    _pattern(
        "todo",
        "low",
        ("java", "ts", "python", "rust"),
        r"\b(?:TODO|FIXME|HACK|XXX)\b",
        "Unresolved TODO/FIXME/HACK/XXX marker",
    ),
    _pattern(
        "unfinished_implementation",
        "high",
        ("java",),
        r"throw\s+new\s+UnsupportedOperationException",
        "Unfinished implementation throws UnsupportedOperationException",
    ),
    _pattern(
        "unfinished_implementation",
        "high",
        ("python",),
        r"raise\s+NotImplementedError",
        "Unfinished implementation raises NotImplementedError",
    ),
    _pattern(
        "unfinished_implementation",
        "high",
        ("rust",),
        r"(?:unimplemented|todo)!\s*\(",
        "Unfinished implementation macro",
    ),
    _pattern(
        "unfinished_implementation",
        "medium",
        ("ts",),
        r"throw\s+new\s+Error\(\s*['\"`](?:not implemented|not supported)",
        "Unfinished implementation error",
        re.IGNORECASE,
    ),
    _pattern(
        "placeholder_string",
        "medium",
        ("java", "ts", "python", "rust"),
        r"['\"](?:not implemented|not supported yet)['\"]",
        "Placeholder message string",
        re.IGNORECASE,
    ),
    _pattern(
        "empty_catch",
        "medium",
        ("java", "ts"),
        rf"catch\s*(?:\([^)]*\))?\s*{EMPTY_JS_JAVA_BODY}",
        "Empty catch block swallows errors",
        re.DOTALL,
    ),
    _pattern(
        "empty_catch",
        "medium",
        ("ts",),
        rf"\.catch\(\s*(?:\([^)]*\)|[A-Za-z_$][\w$]*)?\s*=>\s*{EMPTY_JS_JAVA_BODY}\s*\)",
        "Empty promise catch swallows errors",
        re.DOTALL,
    ),
    _pattern(
        "empty_except",
        "medium",
        ("python",),
        r"except[^\n:]*:\s*(?:#[^\n]*\n\s*)*pass\b",
        "Empty except block swallows errors",
    ),
    _pattern(
        "type_escape",
        "medium",
        ("ts",),
        r"@ts-ignore\b",
        "TypeScript error suppression",
    ),
    _pattern(
        "type_escape",
        "low",
        ("ts",),
        r"@ts-expect-error\b",
        "TypeScript expected-error suppression",
    ),
    _pattern(
        "type_escape",
        "medium",
        ("ts",),
        r"\bas\s+any\b",
        "TypeScript as-any type escape",
    ),
    _pattern(
        "lint_suppression",
        "low",
        ("ts",),
        r"eslint-disable(?:-next-line|-line)?\b",
        "ESLint suppression",
    ),
    _pattern(
        "lint_suppression",
        "low",
        ("java",),
        r"@Suppress(?:Warnings|FBWarnings)\s*\(",
        "Java warning suppression",
    ),
    _pattern(
        "lint_suppression",
        "low",
        ("python",),
        r"#\s*(?:noqa|type:\s*ignore)\b",
        "Python lint/type suppression",
    ),
    _pattern(
        "lint_suppression",
        "low",
        ("rust",),
        r"#\[\s*allow\s*\(",
        "Rust lint allowance",
    ),
)


def _relative_posix(path: Path) -> str:
    return path.relative_to(REPO_ROOT).as_posix()


def _should_skip(path: Path) -> bool:
    rel = _relative_posix(path)
    if rel in SKIP_RELATIVE_PATHS:
        return True
    parts = set(path.relative_to(REPO_ROOT).parts[:-1])
    return bool(parts & SKIP_DIR_NAMES)


def _iter_source_files() -> list[Path]:
    files: list[Path] = []
    for root_name in SCAN_ROOTS:
        root = REPO_ROOT / root_name
        if not root.is_dir():
            continue
        for path in root.rglob("*"):
            if not path.is_file():
                continue
            if path.suffix not in EXTENSION_LANGUAGE:
                continue
            if _should_skip(path):
                continue
            files.append(path)
    return sorted(files)


def _finding_id(kind: str, path: str, snippet: str) -> str:
    normalized = re.sub(r"\s+", " ", snippet.strip())
    digest = hashlib.sha1(f"{kind}|{path}|{normalized}".encode("utf-8")).hexdigest()
    return digest[:12]


def _load_allowlist(path: Path) -> list[dict[str, Any]]:
    if not path.exists():
        return []
    data = json.loads(path.read_text(encoding="utf-8"))
    entries = data.get("entries", [])
    return entries if isinstance(entries, list) else []


def _active_allowlist(entries: list[dict[str, Any]], today: date) -> list[dict[str, Any]]:
    active: list[dict[str, Any]] = []
    for entry in entries:
        expires = entry.get("expires")
        if not expires:
            active.append(entry)
            continue
        try:
            expired = date.fromisoformat(str(expires)) < today
        except ValueError:
            print(
                f"quality-audit: allowlist entry has invalid expires date and is ignored: "
                f"{entry.get('path')} ({expires})",
                file=sys.stderr,
            )
            continue
        if expired:
            print(
                f"quality-audit: allowlist entry expired and ignored: {entry.get('path')} ({expires})",
                file=sys.stderr,
            )
            continue
        active.append(entry)
    return active


def _entry_matches(entry: dict[str, Any], finding: Finding) -> bool:
    pattern = str(entry.get("path", ""))
    if not pattern:
        return False
    if finding.path != pattern and not fnmatch.fnmatch(finding.path, pattern):
        return False
    if entry.get("kind") and entry["kind"] != finding.kind:
        return False
    if entry.get("line") is not None and int(entry["line"]) != finding.line:
        return False
    if entry.get("snippetContains") and entry["snippetContains"] not in finding.snippet:
        return False
    return True


def _is_allowed(text: str) -> bool:
    return bool(ALLOWED_COMMENT_RE.search(text))


def _is_comment_line(line: str) -> bool:
    stripped = line.lstrip()
    return stripped.startswith(("//", "/*", "*", "#"))


def _scan_file(path: Path, allowlist: list[dict[str, Any]]) -> list[Finding]:
    language = EXTENSION_LANGUAGE[path.suffix]
    rel_path = _relative_posix(path)
    try:
        text = path.read_text(encoding="utf-8")
    except UnicodeDecodeError:
        text = path.read_text(encoding="utf-8", errors="replace")
    lines = text.splitlines()
    findings: list[Finding] = []

    for pattern in PATTERNS:
        if language not in pattern.languages:
            continue
        for match in pattern.regex.finditer(text):
            line_no = text.count("\n", 0, match.start()) + 1
            snippet = lines[line_no - 1].strip() if 0 < line_no <= len(lines) else match.group(0).strip()
            snippet = snippet[:240]
            previous = lines[line_no - 2] if line_no >= 2 else ""
            matched_text = match.group(0)
            if (
                _is_allowed(snippet)
                or (_is_comment_line(previous) and _is_allowed(previous))
                or _is_allowed(matched_text)
            ):
                continue
            finding = Finding(
                id=_finding_id(pattern.kind, rel_path, snippet),
                kind=pattern.kind,
                severity=pattern.severity,
                language=language,
                path=rel_path,
                line=line_no,
                snippet=snippet,
                message=pattern.message,
            )
            if any(_entry_matches(entry, finding) for entry in allowlist):
                continue
            findings.append(finding)
    return findings


def _dedupe(findings: list[Finding]) -> list[Finding]:
    seen: set[tuple[str, int, str]] = set()
    unique: list[Finding] = []
    for finding in findings:
        key = (finding.path, finding.line, finding.kind)
        if key in seen:
            continue
        seen.add(key)
        unique.append(finding)
    return unique


def _load_baseline_counts(path: Path) -> dict[str, int]:
    if not path.exists():
        return {}
    data = json.loads(path.read_text(encoding="utf-8"))
    counts = data.get("counts")
    if isinstance(counts, dict):
        return {str(key): int(value) for key, value in counts.items()}
    return {str(finding_id): 1 for finding_id in data.get("ids", [])}


def _write_baseline(path: Path, findings: list[Finding]) -> None:
    counts: dict[str, int] = {}
    for finding in findings:
        counts[finding.id] = counts.get(finding.id, 0) + 1
    payload = {
        "schemaVersion": 2,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "counts": dict(sorted(counts.items())),
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def _print_summary(
    findings: list[Finding],
    new_failing: list[Finding],
    stale_baseline: int,
) -> None:
    new_count = sum(1 for f in findings if f.status == "new")
    baselined_count = len(findings) - new_count
    by_severity: dict[str, int] = {}
    for finding in findings:
        by_severity[finding.severity] = by_severity.get(finding.severity, 0) + 1
    severity_summary = " ".join(
        f"{level}={by_severity.get(level, 0)}" for level in ("critical", "high", "medium", "low")
    )
    print(
        f"Quality audit: {len(findings)} finding(s) "
        f"({new_count} new, {baselined_count} baselined); {severity_summary}"
    )
    if stale_baseline > 0:
        print(
            f"Stale baseline entries: {stale_baseline} (run --write-baseline to tighten baseline)"
        )
    if new_failing:
        print(f"New findings at or above fail threshold ({len(new_failing)}):")
        for finding in new_failing[:25]:
            print(
                f"  {finding.path}:{finding.line} [{finding.severity}/{finding.kind}] {finding.snippet}"
            )
        if len(new_failing) > 25:
            print(f"  ... and {len(new_failing) - 25} more")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Run the deterministic GeckoCIRCUITS quality audit.")
    parser.add_argument(
        "--allowlist",
        type=Path,
        default=REPO_ROOT / "quality" / "allowlist.json",
        help="Allowlist JSON path.",
    )
    parser.add_argument(
        "--baseline",
        type=Path,
        default=None,
        help="Baseline JSON path for ratchet comparisons.",
    )
    parser.add_argument(
        "--write-baseline",
        action="store_true",
        help="Write current findings to the --baseline path and exit 0.",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=None,
        help="Write the JSON report to this path.",
    )
    parser.add_argument(
        "--fail-on",
        choices=("none", "low", "medium", "high", "critical"),
        default=DEFAULT_FAIL_ON,
        help="Minimum severity of new findings that fails the run.",
    )
    args = parser.parse_args(argv)

    allowlist = _active_allowlist(_load_allowlist(args.allowlist), date.today())
    findings: list[Finding] = []
    for path in _iter_source_files():
        findings.extend(_scan_file(path, allowlist))
    findings = _dedupe(findings)

    if args.write_baseline:
        if args.baseline is None:
            parser.error("--write-baseline requires --baseline")
        _write_baseline(args.baseline, findings)
        print(f"Wrote baseline with {len({f.id for f in findings})} finding id(s) to {args.baseline}")
        return 0

    findings.sort(key=lambda f: (f.path, f.line, f.kind, f.snippet))
    baseline_counts = _load_baseline_counts(args.baseline) if args.baseline else {}
    remaining = dict(baseline_counts)
    for finding in findings:
        allowance = remaining.get(finding.id, 0)
        if allowance > 0:
            finding.status = "baselined"
            remaining[finding.id] = allowance - 1
        else:
            finding.status = "new"

    fail_rank = 0 if args.fail_on == "none" else SEVERITY_ORDER[args.fail_on]
    new_failing = [
        finding
        for finding in findings
        if finding.status == "new" and SEVERITY_ORDER[finding.severity] >= fail_rank
    ]

    stale_baseline = sum(max(0, count) for count in remaining.values())

    report = {
        "schemaVersion": 1,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "scannedRoots": list(SCAN_ROOTS),
        "baseline": str(args.baseline) if args.baseline else None,
        "failOn": args.fail_on,
        "summary": {
            "total": len(findings),
            "new": sum(1 for f in findings if f.status == "new"),
            "baselined": sum(1 for f in findings if f.status == "baselined"),
            "newFailing": len(new_failing),
            "staleBaseline": stale_baseline,
        },
        "findings": [finding.to_dict() for finding in findings],
    }
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    _print_summary(findings, new_failing, stale_baseline)
    return 1 if new_failing else 0


if __name__ == "__main__":
    raise SystemExit(main())
