---
name: wrong-dirname-mismatch
description: Test skill where the directory name does not match the frontmatter name field.
metadata:
  product_area: "PLATFORM_PRODUCTIVITY"
---

# Wrong Directory Name Test

This fixture is used to test that the `directory_name_matches` lint check catches
skills placed in a directory whose name does not match the frontmatter `name` field.

## Usage

Use this fixture when testing that the lint verifier rejects skills with a directory
name that differs from their declared `name` (e.g., `ai/mode-dashboard` instead of
`ai-mode-dashboard`).

## Examples

```bash
python verify.py skill-testing/tests/fixtures/wrong-dirname/
# Should fail with directory-name-matches error
```
