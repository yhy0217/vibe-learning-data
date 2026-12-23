#!/usr/bin/env python3
"""
check-portkey-auth.py — Verify Samurai MCP uses mcp-bot with a PAT

The spec-apply skill dispatches tasks to Samurai. PRs must be attributed to the
user, not faire-pr-bot. That requires Samurai via mcp-bot-api.faire.team (Portkey
under the hood) with a personal access token in the Authorization header.
Localhost MCP proxies bypass that path.

Usage:
    python3 check-portkey-auth.py [--config PATH]

Exit codes:
    0 — Samurai MCP is configured correctly (mcp-bot + PAT)
    1 — Misconfigured or missing (message to stderr)
"""

import argparse
import json
import sys
from pathlib import Path

MCP_BOT_HOST = "mcp-bot-api.faire.team"
# Accepted until mcp-bot.faire.team drops its skip-auth bypass; `faire mcp sync` rewrites it.
LEGACY_MCP_BOT_HOST = "mcp-bot.faire.team"
PORTKEY_HOST = "mcp.portkey.ai"
LOCALHOST_PATTERNS = ("localhost", "127.0.0.1")
RECOVERY_CMD = "faire auth && faire mcp sync cursor  # (or: faire mcp sync claude)"
SETUP_DOC = (
    "https://www.notion.so/faire/Assigning-tasks-to-Samurai-background-agent-"
    "2542efb5c25a807d87b2c8ec1491f1d0"
)


def get_default_config_paths() -> list[tuple[Path, str]]:
    """Return (path, tool_name) for known MCP config locations."""
    home = Path.home()
    cwd = Path.cwd()
    return [
        (home / ".cursor" / "mcp.json", "cursor"),
        (home / ".claude" / "settings.json", "claude"),
        (home / ".codex" / "mcp.json", "codex"),
        (cwd / ".cursor" / "mcp.json", "cursor"),
        (cwd / ".mcp.json", "cursor"),
    ]


def read_mcp_servers(config_path: Path) -> dict | None:
    """Read config file and return mcpServers dict, or None if not found/invalid."""
    if not config_path.is_file():
        return None
    try:
        data = json.loads(config_path.read_text())
    except (OSError, json.JSONDecodeError):
        return None
    servers = data.get("mcpServers") if isinstance(data, dict) else None
    if isinstance(servers, dict):
        return servers
    return None


def get_samurai_entry(servers: dict) -> dict | None:
    """Return the samurai server config dict, or None."""
    samurai = servers.get("samurai") if servers else None
    return samurai if isinstance(samurai, dict) else None


def get_samurai_url(servers: dict) -> str | None:
    """Extract Samurai MCP server URL from mcpServers dict."""
    entry = get_samurai_entry(servers)
    if entry is None:
        return None
    url = entry.get("url")
    return url if isinstance(url, str) else None


def get_samurai_headers(servers: dict) -> dict | None:
    """Extract headers dict from samurai server config."""
    entry = get_samurai_entry(servers)
    if entry is None:
        return None
    headers = entry.get("headers")
    return headers if isinstance(headers, dict) else None


def has_bearer_token(headers: dict | None) -> bool:
    """True if Authorization is a non-empty Bearer token."""
    if not headers:
        return False
    auth = headers.get("Authorization")
    if not isinstance(auth, str) or not auth.startswith("Bearer "):
        return False
    token = auth[7:].strip()
    return len(token) > 0


def url_uses_localhost(url: str) -> bool:
    lower = url.lower()
    return any(p in lower for p in LOCALHOST_PATTERNS)


def _footer() -> str:
    return f"Setup guide: {SETUP_DOC}\nRun: {RECOVERY_CMD}"


def check_samurai_auth(config_path: Path | None) -> tuple[bool, str, str | None]:
    """
    Check Samurai MCP: not localhost, using a valid host, and (sometimes) a PAT.

    Returns:
        (ok, message, tool_name)
    """
    paths = [(config_path, "config")] if config_path else get_default_config_paths()
    for path, tool in paths:
        if config_path and path != config_path:
            continue
        if not path.is_file():
            continue
        servers = read_mcp_servers(path)
        if servers is None:
            continue
        url = get_samurai_url(servers)
        if url is None:
            continue
        if url_uses_localhost(url):
            return (
                False,
                "Samurai MCP is using a localhost URL, which bypasses Portkey auth. "
                "PRs will be attributed to faire-pr-bot instead of you.\n" + _footer(),
                tool,
            )
        # Portkey-hosted MCP is a valid configuration; URL alone is sufficient.
        if PORTKEY_HOST in url:
            return (
                True,
                f"Samurai MCP is configured with {PORTKEY_HOST}.",
                tool,
            )

        if MCP_BOT_HOST not in url and LEGACY_MCP_BOT_HOST not in url:
            return (
                False,
                f"Samurai MCP URL must use {MCP_BOT_HOST} or {PORTKEY_HOST} (e.g. via `faire mcp sync cursor` or `faire mcp sync claude`). "
                "PRs will be attributed to faire-pr-bot otherwise.\n" + _footer(),
                tool,
            )
        headers = get_samurai_headers(servers)
        if not has_bearer_token(headers):
            return (
                False,
                "Samurai MCP is configured but missing a PAT (Bearer token). "
                "PRs will be attributed to faire-pr-bot instead of you.\n" + _footer(),
                tool,
            )
        return (
            True,
            "Samurai MCP is configured with mcp-bot and a PAT.",
            tool,
        )
    return (
        False,
        "Samurai MCP not found in any known MCP config.\n" + _footer(),
        None,
    )


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Verify Samurai MCP uses mcp-bot-api.faire.team with a PAT for correct PR attribution."
    )
    parser.add_argument(
        "--config",
        type=Path,
        default=None,
        help="Path to MCP config file (e.g. ~/.cursor/mcp.json or ~/.claude/settings.json). If not set, standard paths are checked.",
    )
    args = parser.parse_args()
    ok, message, _ = check_samurai_auth(args.config)
    if ok:
        print(message)
        sys.exit(0)
    print(message, file=sys.stderr)
    sys.exit(1)


if __name__ == "__main__":
    main()
