#!/usr/bin/env python3
"""Validate MkDocs navigation targets and relative Markdown links."""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path
from urllib.parse import unquote

REPO_ROOT = Path(__file__).resolve().parent.parent
DOCS_DIR = REPO_ROOT / "docs"
DEFAULT_CONFIG = REPO_ROOT / "mkdocs.yml"

LINK_RE = re.compile(r"!?\[[^\]]*\]\(([^)]+)\)")
NAV_MD_RE = re.compile(r"['\"]?([A-Za-z0-9_\-./]+\.md)['\"]?")
FENCE_RE = re.compile(r"(```.*?```|~~~.*?~~~)", re.DOTALL)
INLINE_CODE_RE = re.compile(r"`[^`\n]*`")
EXTERNAL_PREFIXES = ("http://", "https://", "mailto:", "tel:", "#", "{{", "{%", "<")


def _strip_code(text: str) -> str:
    text = FENCE_RE.sub("", text)
    return INLINE_CODE_RE.sub("", text)


def _nav_targets(config_path: Path) -> list[str]:
    lines = config_path.read_text(encoding="utf-8").splitlines()
    targets: list[str] = []
    in_nav = False
    for line in lines:
        if re.match(r"^nav:\s*$", line):
            in_nav = True
            continue
        if in_nav and line and not line[0].isspace() and not line.startswith("#"):
            break
        if not in_nav:
            continue
        if line.lstrip().startswith("#"):
            continue
        targets.extend(NAV_MD_RE.findall(line))
    return targets


def _resolve_target(md_file: Path, raw_target: str) -> Path | None:
    target = raw_target.strip()
    if not target:
        return None
    target = target.split()[0].strip("<>")
    if target.startswith(EXTERNAL_PREFIXES):
        return None
    target = target.split("#", 1)[0].split("?", 1)[0]
    if not target:
        return None
    target = unquote(target)
    base = DOCS_DIR if target.startswith("/") else md_file.parent
    candidate = (base / target.lstrip("/")).resolve()
    return candidate


def _check_nav(config_path: Path) -> list[tuple[str, str]]:
    findings: list[tuple[str, str]] = []
    nav_targets = _nav_targets(config_path)
    nav_set = set(nav_targets)
    for target in nav_targets:
        if not (DOCS_DIR / target).exists():
            findings.append(("nav_missing_target", target))
    for md_file in sorted(DOCS_DIR.rglob("*.md")):
        rel = md_file.relative_to(DOCS_DIR).as_posix()
        if rel not in nav_set:
            findings.append(("not_in_nav", rel))
    return findings


def _check_links() -> list[tuple[str, str]]:
    findings: list[tuple[str, str]] = []
    for md_file in sorted(DOCS_DIR.rglob("*.md")):
        text = _strip_code(md_file.read_text(encoding="utf-8", errors="replace"))
        rel = md_file.relative_to(REPO_ROOT).as_posix()
        for match in LINK_RE.finditer(text):
            raw_target = match.group(1)
            resolved = _resolve_target(md_file, raw_target)
            if resolved is None:
                continue
            try:
                resolved.relative_to(DOCS_DIR.resolve())
            except ValueError:
                findings.append((rel, raw_target.strip()))
                continue
            if not resolved.exists():
                findings.append((rel, raw_target.strip()))
    return findings


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Check MkDocs nav and relative links.")
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument(
        "--fail-on",
        choices=("none", "links", "all"),
        default="all",
        help="Which finding categories fail the run.",
    )
    args = parser.parse_args(argv)

    findings: list[tuple[str, str, str]] = []
    for kind, value in _check_nav(args.config):
        findings.append((kind, value, ""))
    for source, target in _check_links():
        findings.append(("broken_internal_link", source, target))

    if args.fail_on == "none":
        failing: list[tuple[str, str, str]] = []
    elif args.fail_on == "links":
        failing = [f for f in findings if f[0] != "not_in_nav"]
    else:
        failing = findings

    by_kind: dict[str, int] = {}
    for kind, _, _ in findings:
        by_kind[kind] = by_kind.get(kind, 0) + 1
    summary = " ".join(f"{kind}={count}" for kind, count in sorted(by_kind.items()))
    print(f"Docs check: {len(findings)} finding(s); {summary or 'clean'}")
    for kind, first, second in findings[:50]:
        print(f"  {kind}: {first}{' -> ' + second if second else ''}")
    if len(findings) > 50:
        print(f"  ... and {len(findings) - 50} more")
    return 1 if failing else 0


if __name__ == "__main__":
    raise SystemExit(main())
