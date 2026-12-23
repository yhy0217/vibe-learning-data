"""Tests for prewarm-repo-cache.py."""

from __future__ import annotations

import importlib.util
from pathlib import Path

import pytest

SCRIPT_PATH = Path(__file__).parent.parent / "prewarm-repo-cache.py"


@pytest.fixture
def prewarm_module():
    spec = importlib.util.spec_from_file_location("prewarm_repo_cache", SCRIPT_PATH)
    assert spec is not None
    assert spec.loader is not None

    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def test_clone_repo_uses_blobless_shallow_clone(prewarm_module, monkeypatch) -> None:
    popen_calls: list[list[str]] = []

    def fake_popen(cmd: list[str], stdout: int, stderr: int) -> None:
        popen_calls.append(cmd)
        assert stdout == prewarm_module.subprocess.DEVNULL
        assert stderr == prewarm_module.subprocess.DEVNULL
        return None

    monkeypatch.setattr(prewarm_module.subprocess, "Popen", fake_popen)

    prewarm_module.clone_repo("Faire/backend", Path("/tmp/backend"))

    assert popen_calls == [
        [
            "gh",
            "repo",
            "clone",
            "Faire/backend",
            "/tmp/backend",
            "--",
            "--depth",
            "1",
            "--filter=blob:none",
        ]
    ]


def test_main_clones_missing_repo(
    prewarm_module, monkeypatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    cache_path = tmp_path / "backend"
    clone_calls: list[tuple[str, Path]] = []

    monkeypatch.setattr(
        prewarm_module,
        "load_config",
        lambda _script_dir: {
            "repos": {
                "backend": {
                    "github": "Faire/backend",
                    "cache": str(cache_path),
                }
            }
        },
    )
    monkeypatch.setattr(
        prewarm_module,
        "clone_repo",
        lambda github_slug, resolved_cache_path: clone_calls.append(
            (github_slug, resolved_cache_path)
        ),
    )
    monkeypatch.setattr(
        prewarm_module,
        "refresh_repo",
        lambda _cache_path: pytest.fail("refresh_repo should not be called"),
    )

    prewarm_module.main()

    assert clone_calls == [("Faire/backend", cache_path)]
    output = capsys.readouterr().out
    assert "Repo cache update (background):" in output
    assert "backend" in output
    assert "cloning Faire/backend (new)" in output
    assert "Cache will be ready for /spec-explore." in output


def test_main_refreshes_stale_repo(
    prewarm_module, monkeypatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    cache_path = tmp_path / "frontend"
    cache_path.mkdir()
    refresh_calls: list[Path] = []

    monkeypatch.setattr(
        prewarm_module,
        "load_config",
        lambda _script_dir: {
            "repos": {
                "frontend": {
                    "github": "Faire/frontend",
                    "cache": str(cache_path),
                }
            }
        },
    )
    monkeypatch.setattr(
        prewarm_module,
        "clone_repo",
        lambda _github_slug, _cache_path: pytest.fail(
            "clone_repo should not be called"
        ),
    )
    monkeypatch.setattr(
        prewarm_module,
        "refresh_repo",
        lambda resolved_cache_path: refresh_calls.append(resolved_cache_path),
    )
    monkeypatch.setattr(prewarm_module, "last_fetch_age_days", lambda _cache_path: 12.2)

    prewarm_module.main()

    assert refresh_calls == [cache_path]
    output = capsys.readouterr().out
    assert "frontend" in output
    assert "refreshing (12 days old)" in output


def test_main_skips_fresh_repo(
    prewarm_module, monkeypatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    cache_path = tmp_path / "datascience"
    cache_path.mkdir()

    monkeypatch.setattr(
        prewarm_module,
        "load_config",
        lambda _script_dir: {
            "repos": {
                "datascience": {
                    "github": "Faire/datascience",
                    "cache": str(cache_path),
                }
            }
        },
    )
    monkeypatch.setattr(
        prewarm_module,
        "clone_repo",
        lambda _github_slug, _cache_path: pytest.fail(
            "clone_repo should not be called"
        ),
    )
    monkeypatch.setattr(
        prewarm_module,
        "refresh_repo",
        lambda _cache_path: pytest.fail("refresh_repo should not be called"),
    )
    monkeypatch.setattr(prewarm_module, "last_fetch_age_days", lambda _cache_path: 2.1)

    prewarm_module.main()

    output = capsys.readouterr().out
    assert "datascience" in output
    assert "skipped (2 days old, fresh)" in output
