# merge_blocks

Entries that stop a PR from merging. Each entry has `blocks`, a map of named blocks, each with a `message`. A later entry or nested file can waive a block by setting its id to `false`. Entries take `applies_when`, `reason` and `expires_on` (a date like `2026-11-21`).

## Examples

### A label that blocks merging

```yaml
version: 2
merge_blocks:
  - reason: PRs labeled DO NOT MERGE can't merge
    applies_when:
      labels:
        all_of:
          - DO NOT MERGE
    blocks:
      pr-is-labeled-do-not-merge:
        message: PR is labeled DO NOT MERGE
```

### Waive a block in a nested folder

A nested `.fsr.yml` waives the block by id.

```yaml
version: 2
merge_blocks:
  - reason: DO NOT MERGE doesn't block in this folder
    blocks:
      pr-is-labeled-do-not-merge: false
```
