## spec-fast promptfoo tests

Promptfoo enactment tests for the `spec-fast` skill.

These tests check that, for a scoped quick-change prompt, the agent:

- loads the `spec-fast` skill
- produces `frd.md` and `tasks.md` artifacts in the sandbox
- generates task output that looks like the intended TDD-style vertical-slice plan

### Local setup

From `plugins/sdd/`:

- `uv sync`

Then from `plugins/sdd/tests/`:

- `uv run npx --yes js-yaml spec-fast/promptfooconfig.yaml`

### Run locally

Requires `ANTHROPIC_API_KEY` for live model execution:

- From `plugins/sdd/tests/` run:
  - `uv run npx --yes promptfoo@latest eval -c spec-fast/promptfooconfig.yaml --no-cache`

### Notes

- The suite uses the shared `tests/provider.py` shim.
- Assertions are intentionally structural and deterministic where possible.
- The prompts ask for a quick-change plan and assert on the emitted `frd.md` / `tasks.md` artifacts rather than full natural-language exact matches.
