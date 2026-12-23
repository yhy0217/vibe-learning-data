"""Unit tests for scripts/dogstatsd_metrics.py."""

from __future__ import annotations

import importlib.util
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "dogstatsd_metrics.py"


class _FakeSock:
    """Stand-in for a DogStatsD Unix socket; captures the packet sent."""

    def __init__(self, captured):
        self._captured = captured

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False

    def connect(self, path):
        self._captured["path"] = path

    def send(self, data):
        self._captured["packet"] = data


def _load_module():
    spec = importlib.util.spec_from_file_location("dogstatsd_metrics", SCRIPT)
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def test_normalizes_unix_socket_scheme() -> None:
    module = _load_module()

    assert (
        module.normalize_dogstatsd_socket("unix:///var/run/datadog/dsd.socket")
        == "/var/run/datadog/dsd.socket"
    )
    assert module.normalize_dogstatsd_socket("  /tmp/dsd.socket  ") == "/tmp/dsd.socket"
    assert module.normalize_dogstatsd_socket("") is None
    assert module.normalize_dogstatsd_socket(None) is None


def test_emits_metric_packet(monkeypatch) -> None:
    module = _load_module()
    monkeypatch.setenv("DD_DOGSTATSD_SOCKET", "unix:///tmp/dsd.socket")
    captured: dict = {}
    monkeypatch.setattr(module.socket, "socket", lambda *a, **k: _FakeSock(captured))

    error = module.emit_dogstatsd_metric(
        "example.metric",
        2,
        "g",
        [("mode", "shadow"), ("empty", ""), ("repo_type", "frontend")],
    )

    assert error is None
    assert captured["path"] == "/tmp/dsd.socket"
    assert captured["packet"].decode() == (
        "example.metric:2|g|#mode:shadow,repo_type:frontend"
    )


def test_missing_required_socket_is_reported(monkeypatch, tmp_path: Path) -> None:
    module = _load_module()
    missing = tmp_path / "missing.socket"
    monkeypatch.setenv("DD_DOGSTATSD_SOCKET", str(missing))
    calls: list = []
    monkeypatch.setattr(module.socket, "socket", lambda *a, **k: calls.append(1))

    error = module.emit_dogstatsd_metric(
        "example.metric",
        1,
        "c",
        require_existing_socket=True,
    )

    assert calls == []
    assert error == f"dogstatsd socket not found: {missing}"


def test_oserror_is_returned(monkeypatch) -> None:
    module = _load_module()
    monkeypatch.setenv("DD_DOGSTATSD_SOCKET", "/tmp/dsd.socket")

    def boom(*args, **kwargs):
        raise OSError("socket unavailable")

    monkeypatch.setattr(module.socket, "socket", boom)

    error = module.emit_dogstatsd_metric("example.metric", 1, "c")

    assert error == "OSError: socket unavailable"
