# Builder Tests

`tests/structure/` holds the cross-skill structural contracts for `/idea`, `/groom-ideas`, and
their shared references. Together with the per-skill script tests under
`skills/*/scripts/tests/`, they make up the deterministic suite, which needs no network or
credentials.

```bash
cd plugins/builder
tests/run-deterministic.sh
```

`tests/groom-ideas-bootstrap/` holds optional live Promptfoo enactment tests for the
`/groom-ideas` project bootstrap. They require a configured model provider.
