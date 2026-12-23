## spec-init promptfoo tests

Promptfoo enactment tests for the `spec-init` skill.

These tests check that, for a natural-language feature description, the agent:

- loads the `spec-init` skill
- runs `spec_init.py` to create a spec directory and `spec.json`
- produces a `spec.json` with the correct structure and type classification

### Local setup

From `plugins/sdd/`:

```bash
uv sync
```

### Run locally

Requires `ANTHROPIC_API_KEY`. Run from inside the `spec-init/` directory (paths in the config are relative to this location):

```bash
cd plugins/sdd/tests/spec-init
uv run npx --yes promptfoo@latest eval -c promptfooconfig.yaml --no-cache
```

### Notes

- The suite uses the shared `tests/provider.py` shim.
- No fixtures are needed — spec-init creates from scratch and the sandbox is an empty writable directory.
- Test prompts instruct the agent to skip the confirmation step and not invoke spec-continue, keeping each test scoped to spec-init behavior only.
- `check_spec_json_structure.py` reads the `expected_type` var from the test case to verify classification.
