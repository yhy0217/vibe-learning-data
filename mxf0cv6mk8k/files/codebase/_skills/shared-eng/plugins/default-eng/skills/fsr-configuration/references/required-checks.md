# required_checks

Entries that require checks to pass before merging. Each entry has `checks`, a map from a check name to `true` (the check must pass), `false` (waive an earlier requirement), or settings:

- `passing_conclusions`: the conclusions that count as passing (`success`, `neutral`, `skipped`, and so on).
- `created_by`: the `"@handle"` of the commit status's creator. A result from anyone else, or from a check run, which names no reporter, is ignored as if the check hadn't run.
- `fail_if_not_run`: defaults to true, so a check that never ran fails. With `false`, a check that never ran passes, but one that ran and didn't pass still fails or stays pending.

Entries also take `applies_when`, `reason` and `expires_on`. An entry that has conditions beyond `files.paths` can't both require and waive checks. Split it into two.

## Examples

### Require a check for a directory

```yaml
version: 2
required_checks:
  - reason: Checkout changes must pass the checkout tests
    checks:
      checkout-tests: true
```

### Accept more than success

```yaml
version: 2
required_checks:
  - reason: The lint check may be neutral or skipped, and needn't run on every PR
    checks:
      lint:
        passing_conclusions:
          - success
          - neutral
          - skipped
        fail_if_not_run: false
```

### Trust only one reporter

```yaml
version: 2
required_checks:
  - reason: Only the codegen verifier's status counts
    checks:
      codegen-verified:
        created_by: "@codegen-verifier[bot]"
```
