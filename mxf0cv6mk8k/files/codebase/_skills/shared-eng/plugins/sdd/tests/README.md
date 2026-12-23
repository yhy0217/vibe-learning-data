# SDD Tests

Two kinds of tests live under `plugins/sdd/tests/` and the skill script directories:

1. **Deterministic offline suite** (default) — per-skill script tests plus the
   cross-skill workflow-contract tests. Runs with **no network, no credentials, no
   provider, and no model**.
2. **Optional live Promptfoo enactment tests** — documented separately below; these
   require a model and are never part of the default suite.

## Deterministic offline suite

Canonical command (from `plugins/sdd`):

```bash
cd plugins/sdd && tests/run-deterministic.sh
```

This is the same runner CI uses (`.github/workflows/test-sdd-scripts.yml`). It runs:

- Each skill's `skills/*/scripts/tests` in its own pytest session — a separate session
  per skill is required because the skills have identically-named `tests` packages
  whose `conftest.py` `sys.path` setup collides when collected together.
- The cross-skill workflow-contract tests in `tests/spec-workflows`.

Because collection collides at the repo root, the workflow-contract tests are not
exposed through the same root pytest session. Run them directly with:

```bash
cd plugins/sdd && uv run pytest tests/spec-workflows -v --tb=short
```

### What the workflow-contract tests cover

`tests/spec-workflows/test_workflow_contracts.py` proves the structural contract of the
`product`, `technical`, and fast `quick_change` workflows using minimal fixtures under
`tests/spec-workflows/fixtures/`. It reuses the production artifact ordering from
`skills/spec-validate/scripts/_spec_state_lib.py`
(`product: prd -> frd -> edd -> tasks`; `technical: frd -> edd -> tasks`, PRD optional;
`quick_change: frd -> tasks`) and drives the real validators — `validate_all.py`,
`validate_references.py`, and `skills/spec-draft/scripts/validate_tasks.py` — against
copied temp fixtures.

It asserts:

- Required and forbidden artifacts per workflow (technical has no PRD; fast has no
  PRD/EDD and ships source context).
- Reference chains resolve and follow the production progression order.
- Valid plus representative invalid / out-of-order product and technical progression.
- Fast is a single self-contained output (`frd` + `tasks`, `<= 5` tasks, minimal
  TDD vertical-slice shape).
- Unique task IDs and a resolvable, acyclic task graph, plus negative
  unknown-dependency and cycle checks.

The suite needs no network, credentials, provider, or model. Semantic validation of a
real spec is a separate concern handled by `/spec-validate`.

## Optional live Promptfoo enactment tests

The `tests/spec-init/`, `tests/spec-fast/`, and `tests/spec-import/` directories contain
optional Promptfoo enactment tests that drive the actual skills with a live model. They
are **not** part of the deterministic suite and are **not** run by
`tests/run-deterministic.sh` or CI. Each directory's `README.md` documents its setup;
they require `ANTHROPIC_API_KEY` and network access.
