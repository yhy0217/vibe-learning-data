"""Unit tests for posthog-ops/scripts/normalize_video_batch.py."""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "normalize_video_batch.py"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("normalize_video_batch", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


def test_pending_rows_coerced_to_error(tmp_path: Path) -> None:
    module = _load_module()
    payload = {
        "total_requested": 8,
        "rendered_videos": [
            {"session_id": f"s{i}", "status": "pending", "video_path": None}
            for i in range(8)
        ],
        "errors": [],
    }
    out = module.normalize_batch(payload, tmp_path)

    assert out["total_rendered"] == 0
    assert out["total_skipped"] == 0
    assert out["total_errored"] == 8
    assert out["ready_count"] == 0
    assert out["videos_to_analyze"] == []
    assert out["processing_complete"] is True
    assert all(r["status"] == "error" for r in out["rendered_videos"])
    assert all(r["error"]["type"] == "illegal_status" for r in out["rendered_videos"])


def test_disk_mp4_upgrades_pending_to_rendered(tmp_path: Path) -> None:
    module = _load_module()
    mp4 = tmp_path / "abc.mp4"
    mp4.write_bytes(b"fake-mp4")
    payload = {
        "total_requested": 1,
        "rendered_videos": [
            {"session_id": "abc", "status": "pending", "video_path": str(mp4)}
        ],
        "errors": [],
    }
    out = module.normalize_batch(payload, tmp_path)

    assert out["total_rendered"] == 1
    assert out["ready_count"] == 1
    assert out["videos_to_analyze"][0]["session_id"] == "abc"
    assert out["videos_to_analyze"][0]["status"] == "rendered"


def test_rendered_without_mp4_becomes_error(tmp_path: Path) -> None:
    module = _load_module()
    payload = {
        "total_requested": 1,
        "rendered_videos": [
            {
                "session_id": "missing",
                "status": "rendered",
                "video_path": str(tmp_path / "missing.mp4"),
            }
        ],
        "errors": [],
    }
    out = module.normalize_batch(payload, tmp_path)

    assert out["total_rendered"] == 0
    assert out["total_errored"] == 1
    assert out["ready_count"] == 0
    assert out["rendered_videos"][0]["error"]["type"] == "missing_video"


def test_cli_emits_empty_failure_batch_when_build_output_is_missing(
    tmp_path: Path, capsys
) -> None:
    module = _load_module()
    batch = tmp_path / "build_videos_batch.json"
    code = module.main(["--batch-json", str(batch), "--output-dir", str(tmp_path)])
    assert code == 0
    out = json.loads(capsys.readouterr().out)
    assert out["ready_count"] == 0
    assert out["total_requested"] == 0
    assert out["processing_complete"] is True
    assert out["errors"][0]["type"] == "missing_batch_json"


def test_cli_normalizes_fixture(tmp_path: Path, capsys) -> None:
    module = _load_module()
    batch = tmp_path / "build_videos_batch.json"
    batch.write_text(
        json.dumps(
            {
                "total_requested": 2,
                "rendered_videos": [
                    {"session_id": "a", "status": "pending"},
                    {"session_id": "b", "status": "skipped"},
                ],
                "errors": [],
            }
        ),
        encoding="utf-8",
    )
    code = module.main(["--batch-json", str(batch), "--output-dir", str(tmp_path)])
    assert code == 0
    out = json.loads(capsys.readouterr().out)
    assert out["total_errored"] == 1
    assert out["total_skipped"] == 1
    assert out["ready_count"] == 0
    assert out["processing_complete"] is True


def test_cli_output_dir_optional_defaults_to_batch_parent(
    tmp_path: Path, capsys
) -> None:
    module = _load_module()
    mp4 = tmp_path / "ready.mp4"
    mp4.write_bytes(b"fake-mp4")
    batch = tmp_path / "build_videos_batch.json"
    batch.write_text(
        json.dumps(
            {
                "total_requested": 1,
                "rendered_videos": [{"session_id": "ready", "status": "pending"}],
                "errors": [],
            }
        ),
        encoding="utf-8",
    )
    code = module.main(["--batch-json", str(batch)])
    assert code == 0
    out = json.loads(capsys.readouterr().out)
    assert out["ready_count"] == 1
    assert out["videos_to_analyze"][0]["session_id"] == "ready"
    assert out["videos_to_analyze"][0]["video_path"] == str(mp4)
