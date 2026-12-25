#!/usr/bin/env python3
"""Syncs a release version into the files that carry it.

Usage: python scripts/desktop/set-version.py 1.2.3

Updates desktop/app/tauri.conf.json (installer version), the desktop Cargo.toml
files, and backend/gecko-rest-api application.properties (app.version).
CI calls this with the v* tag before building installers.

Build artifact file names never contain the version: the Maven modules build
as gecko-rest-api.jar / gecko-mcp.jar / gecko-simulation-core.jar (pom
finalName) and are not touched here.
Accepts an optional semver pre-release suffix (e.g. 1.2.3-rc.1) so release
candidate tags can be built without a separate versioning scheme.
"""

import json
import re
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
TAURI_CONF = REPO_ROOT / "desktop" / "app" / "tauri.conf.json"
APP_PROPERTIES = (
    REPO_ROOT / "backend" / "gecko-rest-api" / "src" / "main" / "resources" / "application.properties"
)
CARGO_APP = REPO_ROOT / "desktop" / "app" / "Cargo.toml"
CARGO_ENGINE = REPO_ROOT / "desktop" / "engine" / "Cargo.toml"
CARGO_LOCK = REPO_ROOT / "desktop" / "Cargo.lock"


def update_cargo_version(cargo_path: Path, new_version: str):
    text = cargo_path.read_text(encoding="utf-8")
    new_text, count = re.subn(r'(?m)^version\s*=\s*"[^"]+"', f'version = "{new_version}"', text, count=1)
    if count == 0:
        raise ValueError(f"Could not find package version in {cargo_path}")
    cargo_path.write_text(new_text, encoding="utf-8")


def update_cargo_lock_versions(lock_path: Path, new_version: str, package_names: tuple[str, ...]):
    if not lock_path.exists():
        return
    text = lock_path.read_text(encoding="utf-8")
    for name in package_names:
        pattern = rf'(?m)^(name\s*=\s*"{re.escape(name)}"\r?\nversion\s*=\s*")[^"]+(")'
        text, _ = re.subn(pattern, rf"\g<1>{new_version}\g<2>", text, count=1)
    lock_path.write_text(text, encoding="utf-8")


def compute_versions(raw_tag: str) -> tuple[str, str]:
    """Maps a git tag or version string to (app_version, bundler_semver).

    For CalVer ``<week>-<year>`` (e.g. ``v52-2026``), ``bundler_semver`` uses
    ``<year-2000>.<week>.0`` (e.g. ``26.52.0`` -> ``27.1.0``). This stays
    strictly increasing across year rollovers for Tauri's SemVer updater and
    fits within WiX MSI's ``major <= 255, minor <= 255, build <= 65535`` limits.
    """
    raw = raw_tag.strip().lstrip("v")
    calver_match = re.match(CALVER_PATTERN, raw)
    semver_match = re.match(SEMVER_PATTERN, raw)

    if calver_match:
        week, year = int(calver_match.group(1)), int(calver_match.group(2))
        if not (1 <= week <= 53):
            raise ValueError(f"CalVer week out of range (1..53): {week}")
        if not (2000 <= year <= 2255):
            raise ValueError(f"CalVer year out of range for WiX major (2000..2255): {year}")
        app_version = f"{week}-{year}"
        cargo_tauri_version = f"{year - 2000}.{week}.0"
        return app_version, cargo_tauri_version

    if semver_match:
        app_version = raw
        # The MSI bundler enforces WiX ProductVersion rules: the pre-release
        # identifier must be numeric-only, so "3.1.0-rc.1" is rejected. The
        # installer/bundler version therefore carries the base release only;
        # the full version string (incl. -rc.N) stays in the files below.
        cargo_tauri_version = raw.split("-", 1)[0]
        return app_version, cargo_tauri_version

    raise ValueError(
        "usage: set-version.py <major.minor.patch>[-pre-release] | <week>-<year> (optional leading 'v')"
    )


# Semver with an optional pre-release suffix, e.g. 1.2.3 or 1.2.3-rc.1,
# or calendar week format, e.g. 41-2026 (week-year).
SEMVER_PATTERN = r"^\d+\.\d+\.\d+(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$"
CALVER_PATTERN = r"^(\d{1,2})-(\d{4})$"


def main():
    if len(sys.argv) != 2:
        raise SystemExit(
            "usage: set-version.py <major.minor.patch>[-pre-release] | <week>-<year> (optional leading 'v')"
        )
    raw = sys.argv[1].strip().lstrip("v")
    calver_match = re.match(CALVER_PATTERN, raw)
    try:
        app_version, cargo_tauri_version = compute_versions(raw)
    except ValueError as exc:
        raise SystemExit(str(exc))

    conf = json.loads(TAURI_CONF.read_text(encoding="utf-8"))
    conf["version"] = cargo_tauri_version
    TAURI_CONF.write_text(json.dumps(conf, indent=2) + "\n", encoding="utf-8")

    text = APP_PROPERTIES.read_text(encoding="utf-8")
    APP_PROPERTIES.write_text(
        re.sub(r"(?m)^app\.version=.*$", f"app.version={app_version}", text),
        encoding="utf-8",
    )

    cargo_version = cargo_tauri_version if calver_match else app_version
    update_cargo_version(CARGO_APP, cargo_version)
    update_cargo_version(CARGO_ENGINE, cargo_version)
    update_cargo_lock_versions(CARGO_LOCK, cargo_version, ("gecko-desktop", "gecko-engine"))

    print(
        f"version set to {app_version} (bundler/cargo: {cargo_version}) in "
        f"tauri.conf.json, application.properties, Cargo.toml, Cargo.lock"
    )


if __name__ == "__main__":
    main()
