"""Unit tests for scripts/check-ci.py scope selection and helper parsers."""

from __future__ import annotations

import importlib.util
import sys
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
CHECK_CI_PATH = REPO_ROOT / "scripts" / "check-ci.py"


def _load_check_ci():
    spec = importlib.util.spec_from_file_location("check_ci", CHECK_CI_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    sys.modules["check_ci"] = module
    spec.loader.exec_module(module)
    return module


check_ci = _load_check_ci()


class CheckCiPlanTest(unittest.TestCase):
    def test_docs_only_changes_run_only_docs(self) -> None:
        plan = check_ci.compute_plan(["docs/index.md", "README.md"])
        self.assertTrue(plan.docs)
        self.assertFalse(plan.quality)
        self.assertFalse(plan.frontend)
        self.assertFalse(plan.frontend_audit)
        self.assertFalse(plan.backend)
        self.assertFalse(plan.examples)
        self.assertFalse(plan.desktop)

    def test_frontend_ui_change_runs_quality_and_frontend_only(self) -> None:
        plan = check_ci.compute_plan(["frontend/src/App.tsx"])
        self.assertTrue(plan.quality)
        self.assertTrue(plan.frontend)
        self.assertTrue(plan.frontend_audit)
        self.assertFalse(plan.docs)
        self.assertFalse(plan.backend)
        self.assertFalse(plan.examples)
        self.assertFalse(plan.desktop)

    def test_frontend_examples_ts_change_enables_examples(self) -> None:
        plan = check_ci.compute_plan(["frontend/src/model/examples.ts"])
        self.assertTrue(plan.quality)
        self.assertTrue(plan.frontend)
        self.assertTrue(plan.examples)
        self.assertFalse(plan.backend)
        self.assertFalse(plan.desktop)

    def test_backend_java_change_enables_cross_layer_checks(self) -> None:
        plan = check_ci.compute_plan(["backend/gecko-rest-api/src/main/java/Foo.java"])
        self.assertTrue(plan.quality)
        self.assertTrue(plan.frontend)
        self.assertTrue(plan.backend)
        self.assertTrue(plan.examples)
        self.assertFalse(plan.docs)
        self.assertFalse(plan.desktop)

    def test_desktop_rust_change_enables_quality_and_desktop_only(self) -> None:
        plan = check_ci.compute_plan(["desktop/app/src/commands.rs"])
        self.assertTrue(plan.quality)
        self.assertTrue(plan.desktop)
        self.assertFalse(plan.docs)
        self.assertFalse(plan.frontend)
        self.assertFalse(plan.backend)
        self.assertFalse(plan.examples)

    def test_force_full_enables_all_checks(self) -> None:
        plan = check_ci.compute_plan([], force_full=True)
        self.assertTrue(plan.quality)
        self.assertTrue(plan.docs)
        self.assertTrue(plan.frontend)
        self.assertTrue(plan.frontend_audit)
        self.assertTrue(plan.backend)
        self.assertTrue(plan.examples)
        self.assertTrue(plan.desktop)

    def test_skip_flags_are_respected(self) -> None:
        plan = check_ci.compute_plan(
            None,
            force_full=True,
            skip_examples=True,
            skip_desktop=True,
            skip_audit=True,
        )
        self.assertTrue(plan.quality)
        self.assertTrue(plan.docs)
        self.assertTrue(plan.frontend)
        self.assertTrue(plan.backend)
        self.assertFalse(plan.examples)
        self.assertFalse(plan.desktop)
        self.assertFalse(plan.frontend_audit)


class PrePushParsingTest(unittest.TestCase):
    def test_parse_pre_push_refs_and_delete_only(self) -> None:
        zero = "0" * 40
        refs = check_ci.parse_pre_push_refs(f" (delete) {zero} refs/heads/old {'a' * 40}\n")
        self.assertEqual(len(refs), 1)
        changed, force_full, is_delete_only = check_ci.collect_pre_push_changes(refs)
        self.assertEqual(changed, [])
        self.assertFalse(force_full)
        self.assertTrue(is_delete_only)

    def test_release_tag_forces_full_suite(self) -> None:
        zero = "0" * 40
        refs = check_ci.parse_pre_push_refs(f"refs/tags/v1.0.0 {'b' * 40} refs/tags/v1.0.0 {zero}\n")
        changed, force_full, is_delete_only = check_ci.collect_pre_push_changes(refs)
        self.assertIsNone(changed)
        self.assertTrue(force_full)
        self.assertFalse(is_delete_only)

    def test_npm_audit_network_error_detection(self) -> None:
        self.assertTrue(check_ci.is_npm_audit_network_error("npm error code ENOTFOUND"))
        self.assertTrue(check_ci.is_npm_audit_network_error("request failed: EAI_AGAIN registry.npmjs.org"))
        self.assertFalse(
            check_ci.is_npm_audit_network_error("found 2 high severity vulnerabilities\nrun `npm audit fix`")
        )


if __name__ == "__main__":
    unittest.main()
