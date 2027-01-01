"""Unit and integration tests for geckopy Python SDK."""

import json
import os
import struct
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

# Ensure repository root is on sys.path
REPO_ROOT = Path(__file__).resolve().parents[1]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

import geckopy
from geckopy import (
    DEFAULT_RPC_TIMEOUT,
    Circuit,
    GeckoClient,
    GeckoRestClient,
    GeckoRestError,
    decode_gckw_frame,
)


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

    def test_start_handshake_error_does_not_deadlock(self):
        import subprocess
        import time
        from unittest.mock import patch

        script = (
            "import json, sys; "
            "req = json.loads(sys.stdin.readline()); "
            "sys.stdout.write(json.dumps({'jsonrpc': '2.0', 'id': req['id'], "
            "'error': {'code': -32000, 'message': 'init boom'}}) + '\\n'); "
            "sys.stdout.flush(); "
            "time.sleep(5)"
        )
        real_popen = subprocess.Popen
        spawned: list[subprocess.Popen] = []

        def fake_popen(_cmd, **kwargs):
            proc = real_popen([sys.executable, "-c", "import time; " + script], **kwargs)
            spawned.append(proc)
            return proc

        client = GeckoClient(timeout=2.0)
        with patch("geckopy.client.subprocess.Popen", side_effect=fake_popen):
            start = time.monotonic()
            with self.assertRaisesRegex(RuntimeError, "Backend initialization failed"):
                client.start()
            elapsed = time.monotonic() - start

        self.assertLess(elapsed, 2.0, "start() should fail promptly instead of deadlocking")
        self.assertIsNone(client.proc)
        self.assertEqual(len(spawned), 1)
        self.assertIsNotNone(spawned[0].poll(), "Subprocess should have exited after start() failure")

    def test_start_eof_does_not_deadlock(self):
        import subprocess
        import time
        from unittest.mock import patch

        real_popen = subprocess.Popen
        spawned: list[subprocess.Popen] = []

        def fake_popen(_cmd, **kwargs):
            proc = real_popen([sys.executable, "-c", "import sys; sys.stdout.close()"], **kwargs)
            spawned.append(proc)
            return proc

        client = GeckoClient(timeout=2.0)
        with patch("geckopy.client.subprocess.Popen", side_effect=fake_popen):
            start = time.monotonic()
            with self.assertRaisesRegex(RuntimeError, "EOF while communicating"):
                client.start()
            elapsed = time.monotonic() - start

        self.assertLess(elapsed, 2.0, "start() should fail promptly on EOF instead of deadlocking")
        self.assertIsNone(client.proc)
        self.assertEqual(len(spawned), 1)
        self.assertIsNotNone(spawned[0].poll(), "Subprocess should have exited after EOF")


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


def _encode_gckw_v1(
    signals: dict[str, list[float]],
    precision: str = "f64",
    decimated: bool = False,
    original_sample_count: int | None = None,
) -> bytes:
    """Test helper matching SimulationController.getSimulationResultsBinary byte-for-byte."""
    is_f64 = precision == "f64"
    names = list(signals.keys())
    sample_count = len(signals[names[0]]) if names else 0
    manifest = {
        "signals": names,
        "sampleCount": sample_count,
        "originalSampleCount": original_sample_count if original_sample_count is not None else sample_count,
        "decimated": decimated,
        "precision": precision,
    }
    meta_bytes = json.dumps(manifest).encode("utf-8")
    unpadded_end = 24 + len(meta_bytes)
    padding = (8 - (unpadded_end % 8)) % 8
    header = struct.pack(
        "<4sHBBIIII",
        b"GCKW",
        1,
        1 if is_f64 else 0,
        1 if decimated else 0,
        len(names),
        sample_count,
        len(meta_bytes),
        0,
    )
    fmt = f"<{sample_count}{'d' if is_f64 else 'f'}"
    payload = b"".join(struct.pack(fmt, *signals[name]) for name in names)
    return header + meta_bytes + (b"\x00" * padding) + payload


class GeckoRestClientTest(unittest.TestCase):
    """Unit tests for GeckoRestClient, GeckoRestError, and GCKW v1 decoding."""

    def setUp(self):
        self.received_headers: list[dict[str, str]] = []
        self.received_requests: list[tuple[str, str, str]] = []
        parent = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, fmt, *args):
                return

            def _send_json(self, code: int, body: object, content_type: str = "application/json"):
                raw = json.dumps(body).encode("utf-8")
                self.send_response(code)
                self.send_header("Content-Type", content_type)
                self.send_header("Content-Length", str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)

            def do_GET(self):
                parsed = urlparse(self.path)
                parent.received_headers.append({k.lower(): v for k, v in self.headers.items()})
                parent.received_requests.append(("GET", parsed.path, parsed.query))

                if parsed.path == "/gecko/api/health":
                    self._send_json(200, {"status": "UP", "version": "52-2026"})
                elif parsed.path == "/gecko/api/v1/simulations":
                    self._send_json(200, [{"simulationId": "sim-1", "status": "COMPLETED"}])
                elif parsed.path == "/gecko/api/v1/simulations/sim-1":
                    self._send_json(
                        200,
                        {"simulationId": "sim-1", "status": "COMPLETED", "metadata": {"solverType": "tr-bdf2"}},
                    )
                elif parsed.path == "/gecko/api/v1/simulations/sim-missing":
                    self._send_json(
                        404,
                        {
                            "type": "https://geckocircuits.org/problems/not-found",
                            "title": "Not Found",
                            "status": 404,
                            "detail": "Simulation sim-missing does not exist",
                            "errorCode": "NOT_FOUND",
                            "message": "Simulation sim-missing does not exist",
                        },
                        content_type="application/problem+json",
                    )
                elif parsed.path == "/gecko/api/v1/simulations/sim-1/results/binary":
                    qs = parse_qs(parsed.query)
                    precision = qs.get("precision", ["f32"])[0]
                    frame = _encode_gckw_v1(
                        {"time": [0.0, 1e-6, 2e-6], "v_out": [0.0, 5.25, 10.5]},
                        precision=precision,
                        decimated="maxPoints" in qs,
                        original_sample_count=100 if "maxPoints" in qs else 3,
                    )
                    self.send_response(200)
                    self.send_header("Content-Type", "application/octet-stream")
                    self.send_header("Content-Length", str(len(frame)))
                    self.end_headers()
                    self.wfile.write(frame)
                else:
                    self._send_json(404, {"title": "Not Found", "detail": parsed.path}, "application/problem+json")

            def do_POST(self):
                length = int(self.headers.get("Content-Length", "0"))
                raw = self.rfile.read(length).decode("utf-8") if length else "{}"
                parent.received_headers.append({k.lower(): v for k, v in self.headers.items()})
                parent.received_requests.append(("POST", self.path, raw))
                if self.path == "/gecko/api/v1/simulations":
                    self._send_json(202, {"simulationId": "sim-1", "status": "PENDING"})
                else:
                    self._send_json(404, {"title": "Not Found", "detail": self.path}, "application/problem+json")

        self.server = HTTPServer(("127.0.0.1", 0), Handler)
        port = self.server.server_address[1]
        self.base_url = f"http://127.0.0.1:{port}/gecko/api/v1"
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2.0)

    def test_health_list_create_get_and_api_key(self):
        client = GeckoRestClient(base_url=self.base_url, api_key="secret-xyz", timeout=5.0)
        self.assertEqual(client.health()["status"], "UP")
        self.assertEqual(client.list_simulations()[0]["simulationId"], "sim-1")
        created = client.create_simulation({"circuitId": "c-1", "solverType": "tr-bdf2"})
        self.assertEqual(created["simulationId"], "sim-1")
        fetched = client.get_simulation("sim-1")
        self.assertEqual(fetched["metadata"]["solverType"], "tr-bdf2")
        for hdrs in self.received_headers:
            self.assertEqual(hdrs.get("x-api-key"), "secret-xyz")

    def test_timeout_validation(self):
        for bad in (0, -1, True, float("nan"), float("inf")):
            with self.subTest(bad=bad):
                with self.assertRaises(ValueError):
                    GeckoRestClient(timeout=bad)
                with self.assertRaises(ValueError):
                    GeckoClient(timeout=bad)
        self.assertEqual(GeckoRestClient().timeout, DEFAULT_RPC_TIMEOUT)

    def test_rfc7807_error_parsing(self):
        client = GeckoRestClient(base_url=self.base_url)
        with self.assertRaises(GeckoRestError) as ctx:
            client.get_simulation("sim-missing")
        err = ctx.exception
        self.assertEqual(err.status, 404)
        self.assertEqual(err.title, "Not Found")
        self.assertEqual(err.detail, "Simulation sim-missing does not exist")
        self.assertEqual(err.problem_type, "https://geckocircuits.org/problems/not-found")
        self.assertIsInstance(err.raw, dict)
        self.assertEqual(err.raw.get("errorCode"), "NOT_FOUND")

    def test_gckw_binary_decoding_f64_and_f32(self):
        client = GeckoRestClient(base_url=self.base_url)
        wf64 = client.get_waveforms_binary("sim-1", precision="f64", max_points=3)
        self.assertEqual(wf64["precision"], "f64")
        self.assertTrue(wf64["decimated"])
        self.assertEqual(wf64["original_sample_count"], 100)
        self.assertAlmostEqual(wf64["time"][1], 1e-6, places=15)
        self.assertAlmostEqual(wf64["signals"]["v_out"][2], 10.5, places=12)

        wf32 = client.get_waveforms_binary("sim-1", precision="f32")
        self.assertEqual(wf32["precision"], "f32")
        self.assertFalse(wf32["decimated"])
        self.assertAlmostEqual(wf32["signals"]["v_out"][1], 5.25, places=6)

    def test_decode_gckw_rejects_malformed_frames(self):
        valid = _encode_gckw_v1({"time": [0.0, 1.0], "v_out": [2.0, 3.0]}, precision="f64")
        with self.assertRaises(ValueError):
            decode_gckw_frame(b"BAD!" + valid[4:])
        with self.assertRaises(ValueError):
            decode_gckw_frame(valid[:10])
        with self.assertRaises(ValueError):
            decode_gckw_frame(valid[:-4])
        bad_version = b"GCKW" + struct.pack("<H", 2) + valid[6:]
        with self.assertRaises(ValueError):
            decode_gckw_frame(bad_version)
        bad_precision = valid[:6] + b"\x09" + valid[7:]
        with self.assertRaises(ValueError):
            decode_gckw_frame(bad_precision)


if __name__ == "__main__":
    unittest.main()
