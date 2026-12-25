"""Unit tests for WiX/SemVer-safe CalVer mapping in set-version.py."""

import importlib.util
import unittest
from pathlib import Path

MODULE_PATH = Path(__file__).resolve().parent / "set-version.py"
SPEC = importlib.util.spec_from_file_location("set_version", MODULE_PATH)
assert SPEC and SPEC.loader
set_version = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(set_version)


def semver_tuple(v: str) -> tuple[int, int, int]:
    parts = [int(p) for p in v.split(".")]
    return (parts[0], parts[1], parts[2])


class SetVersionTest(unittest.TestCase):
    def test_calver_maps_to_monotonic_wix_safe_semver(self):
        app_52, bun_52 = set_version.compute_versions("v52-2026")
        self.assertEqual(app_52, "52-2026")
        self.assertEqual(bun_52, "26.52.0")

        app_01, bun_01 = set_version.compute_versions("v01-2027")
        self.assertEqual(app_01, "1-2027")
        self.assertEqual(bun_01, "27.1.0")

        self.assertGreater(semver_tuple(bun_01), semver_tuple(bun_52))

        major, minor, patch = semver_tuple(bun_01)
        self.assertLessEqual(major, 255)
        self.assertLessEqual(minor, 255)
        self.assertLessEqual(patch, 65535)

    def test_semver_and_prerelease(self):
        app, bun = set_version.compute_versions("v3.1.0-rc.2")
        self.assertEqual(app, "3.1.0-rc.2")
        self.assertEqual(bun, "3.1.0")

    def test_invalid_inputs_rejected(self):
        for bad in ("v54-2026", "v0-2026", "v1-1999", "not-a-version"):
            with self.assertRaises(ValueError):
                set_version.compute_versions(bad)


if __name__ == "__main__":
    unittest.main()
