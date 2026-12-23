# shared-eng — Agent Context

## Python projects

All Python projects use [uv](https://github.com/astral-sh/uv) for dependency management.

| Project                      | Directory                                 |
| ---------------------------- | ----------------------------------------- |
| Skill verification framework | `skill-testing/`                          |
| Agent verification framework | `faire-agent-testing/`                    |
| Promptfoo provider library   | `skill-testing/faire-promptfoo-provider/` |
| Faire agentic workflows      | `faire-agentic-workflows/`                |

**Install dependencies** from the project directory:

```bash
uv sync                        # skill-testing/ and faire-agent-testing/
uv sync                        # skill-testing/faire-promptfoo-provider/
uv sync                        # faire-agentic-workflows/
```

**Run commands** in the project environment:

```bash
uv run pytest tests/
uv run python verify.py ...
```

Do not use `pip install`, `poetry`, or manually activate virtualenvs.

## Linting / formatting (Trunk)

```bash
trunk fmt   # format changes first
trunk check # then run linters
```

Fix any reported issues before committing.

## Promptfoo examples

Projects that include `examples/**/promptfooconfig.yaml` configs provide a
`scripts/run-examples.sh` script that discovers and runs every example
end-to-end. Run it after modifying library code under `src/`:

```bash
./scripts/run-examples.sh
```

The script sets `PROMPTFOO_PYTHON` automatically from the uv virtual
environment.

## Before committing

Before committing any code, ensure that trunk successfully formats and checks your code.

```bash
./trunk fmt   # Formats code, auto-fixes most issues
./trunk check # Lints code looking for issues, will try to auto-fix.
```

Do not commit code until trunk is successful.

## Code Review Guidelines

When reviewing code changes, follow these guidelines:

### Plugin-Related Changes

When reviewing changes to plugins in the `plugins/` directory, use the `agent-plugin-maintenance` skill to ensure:

- Both `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` are updated
- Version numbers and metadata are in sync across both manifests
- Plugin structure follows the established conventions
- All new skills have proper documentation
- Validation passes for the modified plugin

See `.agents/skills/agent-plugin-maintenance/SKILL.md` for the complete code review checklist.

## Cursor Cloud specific instructions

This is a tooling/testing monorepo with no long-running services. The Python projects (`skill-testing/`, `faire-agent-testing/`, `skill-testing/faire-promptfoo-provider/`, `faire-agentic-workflows/`, `plugin-testing/`) each have independent virtualenvs managed by `uv sync`. The `plugin-testing/` project also requires Node.js dependencies (`npm install`).

### Running tests and tools

Run commands through `uv run` from the project directory, as in "Python projects" above.

- **Tests:** `cd <project> && uv run pytest tests/` — see the root README and `skill-testing/AGENTS.md` for project-specific details.
- **Skill verification:** `cd skill-testing && uv run python verify.py <skill-dir>`
- **Agent profile verification:** `cd faire-agent-testing && uv run python verify.py <agent.yaml>`
- **Plugin validation:** `cd plugin-testing && uv run python validate_plugin.py --repo-root /workspace plugins/sdd plugins/pr-review`
- **Lint/format:** `./trunk fmt && ./trunk check` from the repo root.

### Known caveats

- The advisory LLM reviewer (`review.py` in `faire-agent-testing`) requires `ANTHROPIC_API_KEY` and posts non-blocking PR-comment feedback. Schema and lint verifiers work without it.
- Trunk downloads its own tool runtimes on first run; subsequent runs are fast.
