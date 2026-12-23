## spec-import promptfoo tests

Promptfoo enactment tests for the `spec-import` skill.

These tests check that, for a `.spec-export.json` manifest, the agent:

- loads the `spec-import` skill
- reads the manifest and copies source artifacts into a `.specs/` directory
- produces a valid `prd.md` with YAML frontmatter and required SDD sections
- writes `import_metadata` to `spec.json` with source, format, timestamp, and artifact list
- auto-drafts an FRD via `spec-draft frd` when the manifest only provides a PRD

### Local setup

From `plugins/sdd/`:

- `uv sync`

Then from `plugins/sdd/tests/`:

- `uv run npx --yes js-yaml spec-import/promptfooconfig.yaml`

### Run locally

Requires `ANTHROPIC_API_KEY` for live model execution:

- From `plugins/sdd/tests/` run:
  - `uv run npx --yes promptfoo@latest eval -c spec-import/promptfooconfig.yaml --no-cache`

### Notes

- The suite uses the shared `tests/provider.py` shim.
- Fixtures are organized into subdirectories (`prd-only/`, `prd-frd/`) because each test scenario needs a `.spec-export.json` manifest alongside its source artifact files.
- Assertions are structural and deterministic where possible, checking for file presence, frontmatter, required sections, and JSON metadata rather than natural-language output.
