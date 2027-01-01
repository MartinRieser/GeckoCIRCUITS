"""GeckoCIRCUITS MCP Client for Python.

Manages process lifecycle and JSON-RPC 2.0 communication with gecko-mcp.jar over stdio.
"""

from __future__ import annotations

import atexit
import json
import math
import os
import queue
import shutil
import struct
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Dict, Optional

DEFAULT_RPC_TIMEOUT: float = 60.0
_UNSET: Any = object()
_GCKW_MAGIC = b"GCKW"
_GCKW_VERSION = 1
_GCKW_FIXED_HEADER_BYTES = 24
_GCKW_PRECISION_F32 = 0
_GCKW_PRECISION_F64 = 1
_GCKW_FLAG_DECIMATED = 1


def _validate_timeout(timeout: Optional[float]) -> Optional[float]:
    """Validates that ``timeout`` is ``None`` or a finite number strictly > 0."""
    if timeout is not None and (
        isinstance(timeout, bool)
        or not isinstance(timeout, (int, float))
        or not math.isfinite(timeout)
        or timeout <= 0
    ):
        raise ValueError(f"timeout must be a finite number > 0 or None, got {timeout!r}")
    return timeout


def _resolve_java_home_executable() -> Optional[Path]:
    """Returns ``$JAVA_HOME/bin/java[.exe]`` when ``JAVA_HOME`` is set and valid."""
    java_home = os.environ.get("JAVA_HOME")
    if not java_home:
        return None
    bin_dir = Path(java_home) / "bin"
    for candidate in (bin_dir / "java.exe", bin_dir / "java"):
        if candidate.is_file():
            return candidate
    return None


def find_repo_root() -> Path:
    """Finds the root of the GeckoCIRCUITS repository."""
    # Check environment variable first
    if "GECKO_HOME" in os.environ:
        p = Path(os.environ["GECKO_HOME"]).resolve()
        if p.exists():
            return p

    # Traverse parents from this file
    cur = Path(__file__).resolve().parent
    for parent in [cur] + list(cur.parents):
        if (parent / "backend" / "gecko-mcp").exists() or (parent / "pom.xml").exists():
            return parent
    return Path.cwd().resolve()


class GeckoClient:
    """Headless GeckoCIRCUITS client communicating with the backend over JSON-RPC 2.0."""

    def __init__(
        self,
        jar_path: Optional[Path | str] = None,
        java_path: Optional[Path | str] = None,
        timeout: Optional[float] = DEFAULT_RPC_TIMEOUT,
    ):
        """Initializes a GeckoClient.

        Args:
            jar_path: Optional explicit path to gecko-mcp.jar.
            java_path: Optional explicit path to the Java executable.
            timeout: Default per-RPC timeout in seconds. Pass ``None`` to wait
                indefinitely (not recommended for automated pipelines).
        """
        self.timeout: Optional[float] = _validate_timeout(timeout)
        self.repo_root = find_repo_root()
        
        # Determine Java binary
        if java_path:
            self.java_path = Path(java_path)
        else:
            bundled_win = self.repo_root / "desktop" / "app" / "engine" / "runtime" / "bin" / "java.exe"
            bundled_nix = self.repo_root / "desktop" / "app" / "engine" / "runtime" / "bin" / "java"
            if bundled_win.exists():
                self.java_path = bundled_win
            elif bundled_nix.exists():
                self.java_path = bundled_nix
            else:
                java_home_exe = _resolve_java_home_executable()
                if java_home_exe is not None:
                    self.java_path = java_home_exe
                else:
                    sys_java = shutil.which("java")
                    self.java_path = Path(sys_java) if sys_java else Path("java")

        # Determine JAR binary
        if jar_path:
            self.jar_path = Path(jar_path)
        else:
            desktop_jar = self.repo_root / "desktop" / "app" / "engine" / "gecko-mcp.jar"
            target_jar = self.repo_root / "backend" / "gecko-mcp" / "target" / "gecko-mcp.jar"
            if desktop_jar.exists():
                self.jar_path = desktop_jar
            elif target_jar.exists():
                self.jar_path = target_jar
            else:
                self.jar_path = desktop_jar

        self.proc: Optional[subprocess.Popen] = None
        self._stdout_queue: Optional[queue.Queue[Optional[bytes]]] = None
        self._next_id = 1
        self._lock = threading.Lock()
        self.stderr_lines: list[str] = []

    def _start_stdout_reader(self, proc: subprocess.Popen) -> queue.Queue[Optional[bytes]]:
        q: queue.Queue[Optional[bytes]] = queue.Queue()

        def read_stdout():
            assert proc.stdout is not None
            try:
                for line in iter(proc.stdout.readline, b""):
                    q.put(line)
            finally:
                q.put(None)

        threading.Thread(target=read_stdout, daemon=True).start()
        return q

    def start(self) -> dict:
        """Starts the backend subprocess and completes the MCP handshake."""
        with self._lock:
            if self.proc is not None and self.proc.poll() is None:
                return {}

            cmd = [str(self.java_path), "-jar", str(self.jar_path)]
            self.proc = subprocess.Popen(
                cmd,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                bufsize=0,
                cwd=str(self.repo_root),
            )

            def read_stderr():
                assert self.proc is not None
                assert self.proc.stderr is not None
                for line in iter(self.proc.stderr.readline, b""):
                    text = line.decode("utf-8", errors="replace").rstrip()
                    self.stderr_lines.append(text)

            threading.Thread(target=read_stderr, daemon=True).start()
            self._stdout_queue = self._start_stdout_reader(self.proc)

            # MCP handshake
            try:
                init_req = {
                    "jsonrpc": "2.0",
                    "id": self._alloc_id(),
                    "method": "initialize",
                    "params": {
                        "protocolVersion": "2024-11-05",
                        "capabilities": {},
                        "clientInfo": {"name": "geckopy-sdk", "version": "1.0"},
                    },
                }
                resp = self._raw_send_receive(init_req)
                if "error" in resp:
                    raise RuntimeError(f"Backend initialization failed: {resp['error']}")

                notif = {"jsonrpc": "2.0", "method": "notifications/initialized"}
                data = json.dumps(notif).encode("utf-8") + b"\n"
                assert self.proc.stdin is not None
                self.proc.stdin.write(data)
                self.proc.stdin.flush()
                return resp.get("result", {})
            except Exception:
                self._close_unlocked()
                raise

    def _alloc_id(self) -> int:
        i = self._next_id
        self._next_id += 1
        return i

    def _raw_send_receive(self, req: dict[str, Any], timeout: Any = _UNSET) -> dict[str, Any]:
        """Writes one JSON-RPC request and waits for its matching response.

        Args:
            req: JSON-RPC 2.0 request object.
            timeout: Optional per-call timeout override in seconds. Omit to use
                ``self.timeout``; pass ``None`` to wait indefinitely.

        Raises:
            TimeoutError: If the backend does not reply before the deadline.
            RuntimeError: If EOF is reached on backend stdout.
        """
        assert self.proc is not None
        assert self.proc.stdin is not None
        assert self.proc.stdout is not None

        effective_timeout: Optional[float] = _validate_timeout(
            self.timeout if timeout is _UNSET else timeout
        )

        if self._stdout_queue is None:
            self._stdout_queue = self._start_stdout_reader(self.proc)
        stdout_q = self._stdout_queue

        data = json.dumps(req).encode("utf-8") + b"\n"
        self.proc.stdin.write(data)
        self.proc.stdin.flush()

        deadline = (time.monotonic() + effective_timeout) if effective_timeout is not None else None
        expected_id = req.get("id")

        while True:
            if deadline is not None:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise TimeoutError(
                        f"Timed out after {effective_timeout}s waiting for gecko-mcp response "
                        f"(id={expected_id}, method={req.get('method')})"
                    )
                try:
                    line = stdout_q.get(timeout=remaining)
                except queue.Empty as exc:
                    raise TimeoutError(
                        f"Timed out after {effective_timeout}s waiting for gecko-mcp response "
                        f"(id={expected_id}, method={req.get('method')})"
                    ) from exc
            else:
                line = stdout_q.get()

            if line is None:
                raise RuntimeError("EOF while communicating with gecko-mcp backend")
            text = line.decode("utf-8", errors="replace").strip()
            if not text:
                continue
            if text.startswith("{"):
                try:
                    msg = json.loads(text)
                except Exception:  # ALLOWED: non-JSON stdout lines are logged as skipped below
                    pass
                else:
                    # Skip notifications (no id) and stale responses from timed-out requests.
                    if expected_id is not None and ("id" not in msg or msg["id"] != expected_id):
                        self.stderr_lines.append(f"[STDOUT_STALE_ID] {text}")
                        continue
                    return msg
            self.stderr_lines.append(f"[STDOUT_SKIP] {text}")

    def call_tool(
        self,
        name: str,
        arguments: Optional[dict[str, Any]] = None,
        timeout: Any = _UNSET,
    ) -> Any:
        """Invokes an MCP tool by name and parses the JSON response."""
        if self.proc is None or self.proc.poll() is not None:
            self.start()

        with self._lock:
            req = {
                "jsonrpc": "2.0",
                "id": self._alloc_id(),
                "method": "tools/call",
                "params": {
                    "name": name,
                    "arguments": arguments or {},
                },
            }
            resp = self._raw_send_receive(req, timeout=timeout)

        if "error" in resp:
            raise RuntimeError(f"Tool '{name}' RPC error: {resp['error']}")

        res = resp.get("result", {})
        if res.get("isError"):
            contents = res.get("content", [{}])
            msg = contents[0].get("text", "Unknown tool error") if contents else "Unknown tool error"
            raise RuntimeError(f"Tool '{name}' failed: {msg}")

        contents = res.get("content", [])
        if contents and contents[0].get("type") == "text":
            text = contents[0].get("text", "")
            try:
                return json.loads(text)
            except Exception:
                return text
        return res

    def _close_unlocked(self) -> None:
        """Terminates the backend subprocess; caller must hold ``self._lock``."""
        if self.proc is not None:
            try:
                self.proc.terminate()
                self.proc.wait(timeout=1.5)
            except Exception:
                try:
                    self.proc.kill()
                except Exception:  # ALLOWED: best-effort process kill during shutdown
                    pass
            self.proc = None
            self._stdout_queue = None

    def close(self):
        """Terminates the backend subprocess cleanly."""
        with self._lock:
            self._close_unlocked()

    def __enter__(self) -> GeckoClient:
        self.start()
        return self

    def __exit__(self, exc_type, exc_val, exc_tb):
        self.close()


# Shared singleton client
_DEFAULT_CLIENT: Optional[GeckoClient] = None
_DEFAULT_LOCK = threading.Lock()


def get_default_client() -> GeckoClient:
    """Returns the process-wide shared GeckoClient instance."""
    global _DEFAULT_CLIENT
    with _DEFAULT_LOCK:
        if _DEFAULT_CLIENT is None:
            _DEFAULT_CLIENT = GeckoClient()
            atexit.register(_cleanup_default_client)
        return _DEFAULT_CLIENT


def _cleanup_default_client():
    global _DEFAULT_CLIENT
    if _DEFAULT_CLIENT is not None:
        _DEFAULT_CLIENT.close()
        _DEFAULT_CLIENT = None


class GeckoRestError(RuntimeError):
    """HTTP error raised by :class:`GeckoRestClient`.

    Parses RFC-7807 / RFC-9457 ``application/problem+json`` bodies when present.
    """

    def __init__(
        self,
        status: int,
        title: str,
        detail: str,
        problem_type: Optional[str] = None,
        raw: Any = None,
    ):
        self.status = int(status)
        self.title = title
        self.detail = detail
        self.problem_type = problem_type
        self.raw = raw
        msg = f"HTTP {self.status}"
        if title:
            msg += f" {title}"
        if detail and detail != title:
            msg += f": {detail}"
        super().__init__(msg)


def decode_gckw_frame(data: bytes) -> dict[str, Any]:
    """Decodes a ``GCKW`` v1 little-endian binary waveform frame.

    Wire format (little-endian):
      - Bytes 0..3: ASCII magic ``"GCKW"``
      - Bytes 4..5: uint16 format version (``1``)
      - Byte 6: uint8 precision (``0`` = float32, ``1`` = float64)
      - Byte 7: uint8 flags (bit 0 = endpoint-preserving stride decimated)
      - Bytes 8..11: uint32 ``signalCount``
      - Bytes 12..15: uint32 ``sampleCount`` (samples per column)
      - Bytes 16..19: uint32 UTF-8 JSON metadata byte length ``M``
      - Bytes 20..23: uint32 reserved (``0``)
      - Bytes 24..24+M-1: UTF-8 JSON manifest
      - Zero padding to the next 8-byte boundary
      - Column-major sample arrays: ``signalCount * sampleCount`` values of f32/f64

    Returns:
        Dictionary with ``time``, ``signals``, ``precision``, ``decimated``,
        ``version``, ``signal_count``, ``sample_count``,
        ``original_sample_count``, and ``manifest``.

    Raises:
        ValueError: If magic, version, precision, manifest, or payload length is invalid.
    """
    if len(data) < _GCKW_FIXED_HEADER_BYTES:
        raise ValueError(
            f"GCKW frame too short: expected at least {_GCKW_FIXED_HEADER_BYTES} bytes, got {len(data)}"
        )
    if data[:4] != _GCKW_MAGIC:
        raise ValueError(f"Invalid GCKW magic bytes: {data[:4]!r}")

    version, precision_code, flags, signal_count, sample_count, meta_len, _reserved = struct.unpack_from(
        "<HBBIIII", data, 4
    )
    if version != _GCKW_VERSION:
        raise ValueError(f"Unsupported GCKW format version: {version}")

    if precision_code == _GCKW_PRECISION_F64:
        precision = "f64"
        bytes_per_sample = 8
        fmt_char = "d"
    elif precision_code == _GCKW_PRECISION_F32:
        precision = "f32"
        bytes_per_sample = 4
        fmt_char = "f"
    else:
        raise ValueError(f"Unsupported GCKW precision code: {precision_code}")

    unpadded_end = _GCKW_FIXED_HEADER_BYTES + meta_len
    if len(data) < unpadded_end:
        raise ValueError(
            f"GCKW frame truncated in manifest: expected at least {unpadded_end} bytes, got {len(data)}"
        )

    try:
        manifest_text = data[_GCKW_FIXED_HEADER_BYTES:unpadded_end].decode("utf-8")
        manifest = json.loads(manifest_text)
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ValueError(f"Invalid GCKW JSON manifest: {exc}") from exc

    if not isinstance(manifest, dict):
        raise ValueError("GCKW JSON manifest must be an object")

    signal_names = manifest.get("signals")
    if not isinstance(signal_names, list) or len(signal_names) != signal_count:
        raise ValueError(
            f"GCKW manifest signal count mismatch: header has {signal_count}, manifest has {signal_names!r}"
        )

    padding = (8 - (unpadded_end % 8)) % 8
    payload_offset = unpadded_end + padding
    expected_payload_bytes = signal_count * sample_count * bytes_per_sample
    expected_total = payload_offset + expected_payload_bytes
    if len(data) < expected_total:
        raise ValueError(
            f"GCKW frame truncated in sample payload: expected {expected_total} bytes, got {len(data)}"
        )

    signals: dict[str, list[float]] = {}
    offset = payload_offset
    column_bytes = sample_count * bytes_per_sample
    for name in signal_names:
        if sample_count > 0:
            values = list(struct.unpack_from(f"<{sample_count}{fmt_char}", data, offset))
        else:
            values = []
        signals[str(name)] = values
        offset += column_bytes

    return {
        "version": version,
        "precision": precision,
        "decimated": bool(flags & _GCKW_FLAG_DECIMATED),
        "signal_count": signal_count,
        "sample_count": sample_count,
        "original_sample_count": manifest.get("originalSampleCount", sample_count),
        "manifest": manifest,
        "time": signals.get("time", []),
        "signals": signals,
    }


def _parse_rest_error(exc: urllib.error.HTTPError) -> GeckoRestError:
    """Converts a ``urllib.error.HTTPError`` into a :class:`GeckoRestError`."""
    status = exc.code
    raw_bytes = b""
    try:
        raw_bytes = exc.read()
    except OSError:  # ALLOWED: fall back to HTTP reason phrase if error stream is unreadable
        raw_bytes = b""

    raw_text = raw_bytes.decode("utf-8", errors="replace") if raw_bytes else ""
    content_type = (exc.headers.get("Content-Type") or "").lower() if exc.headers else ""
    fallback_title = str(exc.reason or f"HTTP {status}")

    if raw_text and ("problem+json" in content_type or "json" in content_type or raw_text.lstrip().startswith("{")):
        try:
            body = json.loads(raw_text)
        except json.JSONDecodeError:
            return GeckoRestError(status=status, title=fallback_title, detail=raw_text, raw=raw_text)
        if isinstance(body, dict):
            title = str(body.get("title") or body.get("error") or fallback_title)
            detail = str(body.get("detail") or body.get("message") or title)
            problem_type_val = body.get("type")
            problem_type = str(problem_type_val) if problem_type_val is not None else None
            return GeckoRestError(
                status=status,
                title=title,
                detail=detail,
                problem_type=problem_type,
                raw=body,
            )
        return GeckoRestError(status=status, title=fallback_title, detail=raw_text, raw=body)

    detail = raw_text.strip() or fallback_title
    return GeckoRestError(status=status, title=fallback_title, detail=detail, raw=raw_text or None)


class GeckoRestClient:
    """Stdlib-only HTTP REST client for ``gecko-rest-api``."""

    def __init__(
        self,
        base_url: str = "http://localhost:8080/gecko/api/v1",
        api_key: Optional[str] = None,
        timeout: Optional[float] = DEFAULT_RPC_TIMEOUT,
    ):
        """Initializes a GeckoRestClient.

        Args:
            base_url: Base API URL (default ``http://localhost:8080/gecko/api/v1``).
            api_key: Optional API key sent as ``X-API-Key``.
            timeout: Per-request timeout in seconds (finite ``> 0`` or ``None``).
        """
        self.base_url: str = base_url.rstrip("/")
        self.api_key: Optional[str] = api_key
        self.timeout: Optional[float] = _validate_timeout(timeout)

    def _headers(self, accept: str = "application/json", content_type: Optional[str] = None) -> dict[str, str]:
        headers = {"Accept": accept}
        if content_type is not None:
            headers["Content-Type"] = content_type
        if self.api_key:
            headers["X-API-Key"] = self.api_key
        return headers

    def _health_url(self) -> str:
        if self.base_url.endswith("/v1"):
            return f"{self.base_url[:-3]}/health"
        return f"{self.base_url}/health"

    def _request_bytes(
        self,
        method: str,
        url: str,
        payload: Optional[dict[str, Any]] = None,
        accept: str = "application/json",
    ) -> bytes:
        body: Optional[bytes] = None
        content_type: Optional[str] = None
        if payload is not None:
            body = json.dumps(payload).encode("utf-8")
            content_type = "application/json"

        req = urllib.request.Request(
            url,
            data=body,
            headers=self._headers(accept=accept, content_type=content_type),
            method=method,
        )
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                return resp.read()
        except urllib.error.HTTPError as exc:
            raise _parse_rest_error(exc) from exc

    def _request_json(
        self,
        method: str,
        url: str,
        payload: Optional[dict[str, Any]] = None,
    ) -> Any:
        raw = self._request_bytes(method, url, payload=payload, accept="application/json")
        if not raw:
            return None
        return json.loads(raw.decode("utf-8"))

    def health(self) -> dict[str, Any]:
        """Checks the REST API health endpoint (``GET /gecko/api/health``)."""
        return self._request_json("GET", self._health_url())

    def list_simulations(self, include_results: Optional[bool] = None) -> Any:
        """Lists simulations (``GET /simulations``)."""
        url = f"{self.base_url}/simulations"
        if include_results is not None:
            query = urllib.parse.urlencode({"includeResults": str(include_results).lower()})
            url = f"{url}?{query}"
        return self._request_json("GET", url)

    def create_simulation(self, payload: dict[str, Any]) -> dict[str, Any]:
        """Submits a simulation job (``POST /simulations``)."""
        return self._request_json("POST", f"{self.base_url}/simulations", payload=payload)

    def get_simulation(self, sim_id: str, include_results: Optional[bool] = None) -> dict[str, Any]:
        """Gets simulation status/results (``GET /simulations/{sim_id}``)."""
        encoded_id = urllib.parse.quote(sim_id, safe="")
        url = f"{self.base_url}/simulations/{encoded_id}"
        if include_results is not None:
            query = urllib.parse.urlencode({"includeResults": str(include_results).lower()})
            url = f"{url}?{query}"
        return self._request_json("GET", url)

    def get_waveforms_binary(
        self,
        sim_id: str,
        precision: str = "f64",
        max_points: Optional[int] = None,
        signals: Optional[list[str]] = None,
        t_start: Optional[float] = None,
        t_end: Optional[float] = None,
    ) -> dict[str, Any]:
        """Fetches and decodes GCKW v1 binary waveforms (``GET /simulations/{sim_id}/results/binary``)."""
        normalized_precision = precision.strip().lower()
        if normalized_precision not in ("f32", "f64"):
            raise ValueError(f"precision must be 'f32' or 'f64', got {precision!r}")
        params: dict[str, Any] = {"precision": normalized_precision}
        if max_points is not None:
            if isinstance(max_points, bool) or not isinstance(max_points, int) or max_points <= 0:
                raise ValueError(f"max_points must be a positive integer, got {max_points!r}")
            params["maxPoints"] = max_points
        if signals:
            params["signals"] = ",".join(signals)
        if t_start is not None:
            params["tStart"] = t_start
        if t_end is not None:
            params["tEnd"] = t_end

        encoded_id = urllib.parse.quote(sim_id, safe="")
        query = urllib.parse.urlencode(params)
        url = f"{self.base_url}/simulations/{encoded_id}/results/binary?{query}"
        data = self._request_bytes("GET", url, accept="application/octet-stream")
        return decode_gckw_frame(data)
