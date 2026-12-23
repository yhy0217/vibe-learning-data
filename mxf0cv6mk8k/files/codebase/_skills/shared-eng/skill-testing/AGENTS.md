# skill-testing — Agent Guidance

This directory contains two Python projects:

| Project                      | Path                                      | Install   |
| ---------------------------- | ----------------------------------------- | --------- |
| Skill verification framework | `skill-testing/`                          | `uv sync` |
| Promptfoo provider library   | `skill-testing/faire-promptfoo-provider/` | `uv sync` |

Each has its own `pyproject.toml`, `uv.lock`, and `tests/` directory.

## Verification checklist

Run these checks **before committing** changes to `skill-testing/` code.

1. **Lint / format** — `trunk fmt && trunk check`
2. **Unit tests** — run in whichever project you changed (or both):
   ```bash
   cd skill-testing && uv run pytest tests/
   cd skill-testing/faire-promptfoo-provider && uv run pytest tests/
   ```
3. **Integration test** (faire-promptfoo-provider only) — requires `ANTHROPIC_API_KEY`:
   ```bash
   cd skill-testing/faire-promptfoo-provider/tests
   npx --yes promptfoo@latest eval --no-cache --config promptfooconfig.yaml
   ```
4. **Examples** (when `faire-promptfoo-provider/src/` is modified):
   ```bash
   cd skill-testing/faire-promptfoo-provider
   ./scripts/run-examples.sh
   ```
