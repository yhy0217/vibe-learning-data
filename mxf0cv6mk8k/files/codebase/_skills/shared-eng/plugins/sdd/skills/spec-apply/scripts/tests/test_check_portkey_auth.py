"""
Tests for check-portkey-auth.py

Validates Samurai MCP config: mcp-bot-api.faire.team (or legacy mcp-bot.faire.team), not localhost, Bearer PAT.

Run: pytest plugins/sdd/skills/spec-apply/scripts/tests/test_check_portkey_auth.py
"""

import json
import subprocess
import sys
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent.parent
CHECK_PORTKEY_AUTH = str(SCRIPTS_DIR / "check-portkey-auth.py")
SETUP_DOC_SNIPPET = "2542efb5c25a807d87b2c8ec1491f1d0"


def run_check(config_path: str | None = None) -> subprocess.CompletedProcess:
    """Run check-portkey-auth.py, optionally with --config."""
    cmd = [sys.executable, CHECK_PORTKEY_AUTH]
    if config_path is not None:
        cmd.extend(["--config", config_path])
    return subprocess.run(cmd, capture_output=True, text=True)


def test_mcp_bot_with_pat_exits_zero(tmp_path: Path) -> None:
    """mcp-bot URL + Bearer token exits 0."""
    config = {
        "mcpServers": {
            "samurai": {
                "type": "http",
                "url": "https://mcp-bot-api.faire.team/mcp/samurai",
                "headers": {"Authorization": "Bearer fake-token"},
            },
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 0, result.stderr
    assert "mcp-bot and a PAT" in result.stdout


def test_legacy_mcp_bot_host_with_pat_exits_zero(tmp_path: Path) -> None:
    """Configs not yet re-synced to mcp-bot-api still pass."""
    config = {
        "mcpServers": {
            "samurai": {
                "type": "http",
                "url": "https://mcp-bot.faire.team/mcp/samurai",
                "headers": {"Authorization": "Bearer fake-token"},
            },
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 0, result.stderr


def test_localhost_with_pat_exits_one(tmp_path: Path) -> None:
    """localhost URL exits 1 even with Bearer token."""
    config = {
        "mcpServers": {
            "samurai": {
                "type": "http",
                "url": "http://localhost:7654/mcp/samurai",
                "headers": {"Authorization": "Bearer fake-token"},
            },
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 1, result.stdout
    assert "localhost" in result.stderr
    assert SETUP_DOC_SNIPPET in result.stderr
    assert "faire mcp sync" in result.stderr


def test_127_with_pat_exits_one(tmp_path: Path) -> None:
    """127.0.0.1 URL exits 1."""
    config = {
        "mcpServers": {
            "samurai": {
                "type": "http",
                "url": "http://127.0.0.1:7654/mcp/samurai",
                "headers": {"Authorization": "Bearer x"},
            },
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 1
    assert "localhost" in result.stderr or "127" in result.stderr


def test_mcp_bot_without_pat_exits_one(tmp_path: Path) -> None:
    """mcp-bot URL without headers exits 1."""
    config = {
        "mcpServers": {
            "samurai": {
                "type": "http",
                "url": "https://mcp-bot-api.faire.team/mcp/samurai",
            },
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 1, result.stdout
    assert "missing a PAT" in result.stderr
    assert SETUP_DOC_SNIPPET in result.stderr


def test_mcp_bot_empty_bearer_exits_one(tmp_path: Path) -> None:
    """Empty Bearer token exits 1."""
    config = {
        "mcpServers": {
            "samurai": {
                "type": "http",
                "url": "https://mcp-bot-api.faire.team/mcp/samurai",
                "headers": {"Authorization": "Bearer "},
            },
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 1, result.stdout
    assert "missing a PAT" in result.stderr


def test_portkey_url_exits_zero(tmp_path: Path) -> None:
    """Portkey URL exits 0 (URL alone is sufficient)."""
    config = {
        "mcpServers": {
            "samurai": {
                "type": "http",
                "url": "https://mcp.portkey.ai/ws-shared/samurai-internal/mcp",
                "headers": {"Authorization": "Bearer x"},
            },
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 0, result.stderr
    assert "mcp.portkey.ai" in result.stdout


def test_portkey_url_without_pat_exits_zero(tmp_path: Path) -> None:
    """Portkey URL exits 0 even without Bearer token."""
    config = {
        "mcpServers": {
            "samurai": {
                "type": "http",
                "url": "https://mcp.portkey.ai/ws-shared/samurai-internal/mcp",
            },
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 0, result.stderr
    assert "mcp.portkey.ai" in result.stdout


def test_config_without_samurai_exits_one(tmp_path: Path) -> None:
    """Config with no samurai server exits 1."""
    config = {
        "mcpServers": {
            "jira": {"type": "http", "url": "https://mcp-bot-api.faire.team/mcp/jira"},
        },
    }
    config_file = tmp_path / "mcp.json"
    config_file.write_text(json.dumps(config))
    result = run_check(str(config_file))
    assert result.returncode == 1, result.stdout
    assert "Samurai MCP not found" in result.stderr
    assert SETUP_DOC_SNIPPET in result.stderr


def test_nonexistent_config_exits_one(tmp_path: Path) -> None:
    """Nonexistent --config file exits 1."""
    config_file = tmp_path / "nonexistent.json"
    assert not config_file.exists()
    result = run_check(str(config_file))
    assert result.returncode == 1
    assert "Samurai MCP not found" in result.stderr
