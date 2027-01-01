"""Unit and integration tests for geckopy Python SDK."""

import os
import sys
import tempfile
import unittest
from pathlib import Path

# Ensure repository root is on sys.path
REPO_ROOT = Path(__file__).resolve().parents[1]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

import geckopy
from geckopy import Circuit, GeckoClient


class GeckopyTest(unittest.TestCase):

    def test_server_status_and_reload(self):
        status = geckopy.server_status()
        self.assertEqual(status.get("status"), "READY")
        self.assertIn("capabilities", status)
        self.assertIn("headless_simulation", status["capabilities"])

        reload_resp = geckopy.reload_server()
        self.assertEqual(reload_resp.get("status"), "RELOADED")
        self.assertGreater(reload_resp.get("free_memory_mb", 0), 0)

    def test_open_modify_and_simulate_buck(self):
        import shutil
        with tempfile.TemporaryDirectory() as tmp_dir:
            buck_tmp = Path(tmp_dir) / "buck-converter.ipes"
            shutil.copy("docs/tutorials/dcdc/buck-converter.ipes", buck_tmp)
            ckt = Circuit.open(str(buck_tmp))
            self.assertTrue(ckt.path.exists())

            # Introspect
            signals = ckt.list_signals()
            self.assertGreater(len(signals), 0)

            # Modify parameter
            ckt.set_parameter("L1", "inductance", 150e-6)

            # Validate DRC
            val = ckt.validate()
            self.assertTrue(val.is_valid)
            self.assertEqual(len(val.errors), 0)

            # Simulate
            result = ckt.simulate(duration=0.01)
            self.assertTrue(result.is_success)
            self.assertAlmostEqual(result.duration, 0.01, places=4)
            self.assertGreater(result.total_steps, 1000)

            # Check metrics dot access (as specified in Phase 7 requirements)
            v_mean = getattr(result.metrics, "v_out_mean", result.metrics.get("v_out_steady_state_dc_volts"))
            self.assertIsNotNone(v_mean)
            self.assertTrue(10.0 < float(v_mean) < 14.0)

            # Waveform signals access
            self.assertIn("v_out", result.waveforms)
            stats = result.waveforms.get_statistics("v_out")
            self.assertIn("mean", stats)

    def test_create_circuit_and_export_svg(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            circuit_file = tmp_dir / "rc_filter.ipes"
            svg_file = tmp_dir / "rc_filter.svg"

            circuit_def = {
                "output_path": str(circuit_file),
                "simulation": {"duration": 0.002, "dt": 1e-6},
                "components": [
                    {
                        "name": "VIN",
                        "type": "VOLTAGE_SOURCE_DC",
                        "nodes": ["in", "0"],
                        "parameters": {"voltage": 10.0},
                    },
                    {
                        "name": "R1",
                        "type": "RESISTOR",
                        "nodes": ["in", "out"],
                        "parameters": {"resistance": 1000.0},
                    },
                    {
                        "name": "C1",
                        "type": "CAPACITOR",
                        "nodes": ["out", "0"],
                        "parameters": {"capacitance": 1e-6},
                    },
                ],
                "control": {
                    "probes": [
                        {"name": "VM_OUT", "type": "VOLTMETER", "target_component": "C1", "signal_name": "v_out"}
                    ]
                },
            }

            ckt = Circuit.create(circuit_def)
            self.assertTrue(circuit_file.exists())

            # Validate
            val = ckt.validate()
            self.assertTrue(val.is_valid)

            # Export SVG
            svg_str = ckt.export_svg(output_path=svg_file, theme="light")
            self.assertTrue(svg_file.exists())
            self.assertGreater(svg_file.stat().st_size, 500)
            self.assertIn("<svg", svg_str)
            self.assertIn("VIN", svg_str)
            self.assertIn("R1", svg_str)
            self.assertIn("C1", svg_str)
            self.assertIn("wire-lk", svg_str)

            # Export Dark Theme SVG
            svg_dark = ckt.export_svg(theme="dark")
            self.assertIn("theme-dark", svg_dark)

            # Simulate
            res = ckt.simulate(duration=0.005)
            self.assertTrue(res.is_success)


class GeckoClientTimeoutTest(unittest.TestCase):
    """Unit tests verifying RPC timeout enforcement without requiring a Java backend."""

    def test_invalid_timeout_rejected(self):
        with self.assertRaises(ValueError):
            GeckoClient(timeout=0)
        with self.assertRaises(ValueError):
            GeckoClient(timeout=-1.5)

    def test_hung_backend_raises_timeout_error(self):
        import subprocess
        import time

        client = GeckoClient(timeout=0.2)
        # Spawn a silent process that keeps stdout open without responding
        proc = subprocess.Popen(
            [sys.executable, "-c", "import time; time.sleep(5)"],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            bufsize=0,
        )
        client.proc = proc
        try:
            start = time.monotonic()
            with self.assertRaises(TimeoutError):
                client._raw_send_receive({"jsonrpc": "2.0", "id": 1, "method": "ping"})
            elapsed = time.monotonic() - start
            self.assertLess(elapsed, 2.0, "Timeout should fire promptly instead of hanging")
        finally:
            client.close()


class GeckoClientJavaResolutionTest(unittest.TestCase):
    """Unit tests verifying JAVA_HOME preference when resolving the Java binary."""

    def test_prefers_java_home_over_path(self):
        from unittest.mock import patch

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            bin_dir = tmp_path / "bin"
            bin_dir.mkdir()
            exe_name = "java.exe" if os.name == "nt" else "java"
            java_exe = bin_dir / exe_name
            java_exe.write_bytes(b"")

            fake_repo = tmp_path / "repo"
            fake_repo.mkdir()
            with (
                patch("geckopy.client.find_repo_root", return_value=fake_repo),
                patch.dict(os.environ, {"JAVA_HOME": str(tmp_path)}),
                patch("geckopy.client.shutil.which", return_value="/usr/bin/java"),
            ):
                client = GeckoClient()
                self.assertEqual(client.java_path, java_exe)

    def test_falls_back_to_which_when_java_home_invalid(self):
        from unittest.mock import patch

        with tempfile.TemporaryDirectory() as tmp:
            fake_repo = Path(tmp) / "repo"
            fake_repo.mkdir()
            with (
                patch("geckopy.client.find_repo_root", return_value=fake_repo),
                patch.dict(os.environ, {"JAVA_HOME": str(Path(tmp) / "missing-jdk")}),
                patch("geckopy.client.shutil.which", return_value="/usr/bin/java"),
            ):
                client = GeckoClient()
                self.assertEqual(client.java_path, Path("/usr/bin/java"))

    def test_explicit_java_path_overrides_java_home(self):
        from unittest.mock import patch

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            bin_dir = tmp_path / "bin"
            bin_dir.mkdir()
            (bin_dir / ("java.exe" if os.name == "nt" else "java")).write_bytes(b"")
            explicit = tmp_path / "custom-java"
            with patch.dict(os.environ, {"JAVA_HOME": str(tmp_path)}):
                client = GeckoClient(java_path=explicit)
                self.assertEqual(client.java_path, explicit)


class CircuitExportSvgTest(unittest.TestCase):
    """Unit tests for Circuit.export_svg inline and file-backed fallback."""

    def _make_circuit(self, tmp_path: Path, response: object) -> Circuit:
        from unittest.mock import MagicMock

        client = MagicMock()
        client.call_tool.return_value = response
        return Circuit(tmp_path / "dummy.ipes", client=client)

    def test_reads_output_path_when_inline_svg_omitted_or_empty(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            svg_file = tmp_path / "out.svg"
            svg_content = "<svg xmlns='http://www.w3.org/2000/svg'><text>µF</text></svg>"
            svg_file.write_text(svg_content, encoding="utf-8")

            for payload in (
                {"output_path": str(svg_file)},
                {"svg": "", "output_path": str(svg_file)},
                {"svg": None, "output_path": str(svg_file)},
            ):
                with self.subTest(payload=payload):
                    ckt = self._make_circuit(tmp_path, payload)
                    self.assertEqual(ckt.export_svg(output_path=svg_file), svg_content)

            for bad_payload in (
                {},
                {"error": "export failed", "output_path": str(svg_file)},
                {"status": "error", "output_path": str(svg_file)},
            ):
                with self.subTest(bad_payload=bad_payload):
                    ckt = self._make_circuit(tmp_path, bad_payload)
                    self.assertEqual(ckt.export_svg(output_path=svg_file), "")

    def test_prefers_inline_svg_when_present(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            svg_file = tmp_path / "out.svg"
            svg_file.write_text("<svg>from-file</svg>", encoding="utf-8")
            ckt = self._make_circuit(tmp_path, {"svg": "<svg>inline</svg>"})
            self.assertEqual(ckt.export_svg(output_path=svg_file), "<svg>inline</svg>")

    def test_returns_empty_when_no_inline_svg_and_no_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            ckt = self._make_circuit(tmp_path, {})
            self.assertEqual(ckt.export_svg(), "")
            self.assertEqual(ckt.export_svg(output_path=tmp_path / "missing.svg"), "")


if __name__ == "__main__":
    unittest.main()
