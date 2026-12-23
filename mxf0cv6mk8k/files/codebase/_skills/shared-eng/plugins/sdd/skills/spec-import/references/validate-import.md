# Validate Imported Files

Read this file **before Step 4** of `spec-import`.

## Goal

Run structural checks on imported files, auto-fix fixable issues, and return the
set of artifacts that are safe to treat as imported.

Output shape:

```text
VALID_ARTIFACTS
FAILED_ARTIFACTS
AUTO_FIX_SUMMARY
```

## 1. Blocking checks

Run these first for each imported file.

### Non-empty

If the file is empty, mark it failed:

```text
{filename}: file is empty — upstream may have produced an incomplete export.
```

### UTF-8 readable markdown

If the file cannot be read as UTF-8, mark it failed:

```text
{filename}: file contains invalid encoding — expected UTF-8 markdown.
```

If either blocking check fails, exclude the artifact from `VALID_ARTIFACTS` and
continue validating the others.

## 2. Fixable structural checks

### YAML frontmatter

Check whether the file starts with frontmatter:

- opening `---`
- closing `---` within the first 20 lines

If frontmatter is missing, record a fixable warning.

### Required frontmatter keys

If frontmatter exists, verify:

- `references`
- `last_modified_at`

Record missing keys as fixable warnings.

## 3. Required headings

### PRD headings

Required H2 headings in `prd.md`:

- `## Opportunity`
- `## Customer Problem`
- `## Business Value`
- `## Objectives`
- `## Success Metrics`
- `## Target Users`
- `## Key Risks`
- `## Constraints`
- `## Dependencies`

### FRD headings

Required H2 headings in `frd.md`:

- `## Overview & Scope`
- `## Actors & Roles`
- `## Functional Requirements`
- `## Edge Cases & Error Handling`

### Equivalent-heading logic

If a required heading is missing, check for a semantic equivalent before adding a
placeholder. Example mappings:

- `## Cross-Team Dependencies` → `## Dependencies`
- `## Metrics` → `## Success Metrics`

## 4. Auto-fix behavior

Fix everything that is safely fixable without prompting.

### Frontmatter auto-fix

If frontmatter is missing, prepend:

```yaml
---
references:
  - prd.md
last_modified_at: 2026-04-08T00:00:00Z
---
```

Adjust the `references` value to match the imported artifact set. For example,
FRD should normally reference `prd.md` if it exists.

If frontmatter exists but is missing keys, insert the missing keys into the
existing block.

### Heading auto-fix

For each missing required section:

1. rename an equivalent heading in place when one exists
2. otherwise append the missing section in template order with a placeholder:

```markdown
## {Section Name}

<!-- TODO: fill in from source material or during review -->
```

## 5. Re-check after patching

After auto-fixes run:

- re-run the structural checks
- confirm the warnings were actually resolved
- record what changed in `AUTO_FIX_SUMMARY`

Example summary:

```text
Auto-fix results:
  🔧 prd.md: fixed 3 warnings
     - Added YAML frontmatter
     - Renamed '## Cross-Team Dependencies' -> '## Dependencies'
     - Added placeholder for '## Constraints'
```

## 6. Optional full validation

After the import-specific checks finish, optionally run:

```bash
spec-validate --quick
```

Treat that output as informational only. It must not block the import.

## 7. Reporting rules

- validation is per artifact, not all-or-nothing
- failed artifacts stay out of `VALID_ARTIFACTS`
- auto-fixed artifacts stay in `VALID_ARTIFACTS`
- report both fixes and unresolved warnings clearly

## 8. Success criteria for this step

This step is complete only when:

- every written artifact is classified as valid or failed
- fixable issues were patched automatically
- the next step can write `import_metadata` from `VALID_ARTIFACTS`
