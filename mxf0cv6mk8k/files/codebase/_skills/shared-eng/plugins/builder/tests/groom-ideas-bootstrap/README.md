## groom-ideas bootstrap promptfoo tests

Enactment tests for Accept → project bootstrap (`groom-ideas/references/bootstrap.md`).

- load the `groom-ideas` skill
- start from an Idea fixture (brief only; the test prompt confirms tier/type during bootstrap)
- run `spec_init.py --json` for **spec-meta** (no `.specs/`)

Requires `ANTHROPIC_API_KEY`:

```bash
cd plugins/builder/tests/groom-ideas-bootstrap
```
