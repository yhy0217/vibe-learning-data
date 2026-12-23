# Feature research: Figma

Adds Figma acceptance criteria to feature research. It uses the `spec-import-figma` skill in this
repository for the Gherkin rules and does not duplicate its scripts.

## When to run

Run when `run.json.feature.figma_urls` is non-empty, or when operation 2 of
[`feature.md`](feature.md) found a `figma.com/design/` or `figma.com/file/` link in a Notion page or
Linear issue.

## Canonical skill and script

Read `<workspace_root>/shared-eng/plugins/sdd/skills/spec-import-figma/SKILL.md` for the Gherkin
rules when that file is readable. When it is not, follow the Gherkin output shape of
`parse_figma_url.py` and the steps below. Parse each URL with its script; never copy the script:

```bash
python3 "<workspace_root>/shared-eng/plugins/sdd/skills/spec-import-figma/scripts/parse_figma_url.py" "<figma-url>"
```

## Differences for feature research

1. Never ask the user a question. Use the Notion, Linear, and PR context from operation 2.
2. Write `$RESEARCH_DIR/acceptance-criteria.md`, not a `.specs/` directory.
3. Set `artifacts.acceptance_criteria` to `acceptance-criteria.md` in `research.json`, and add each
   Figma URL to `sources` with `kind: "figma"`. The file is then uploaded next to `research.json`.
4. Add the summary sections **Design acceptance criteria** (a pointer to the file; do not restate
   numeric limits there) and **Sources** (the Figma URLs). Put the Notion, Linear, and Figma
   narrative constraints in **Design decisions** only when they are not numeric thresholds copied from
   Gherkin.

## Figma tools

Use the Figma tools the session provides (design context and screenshot) to read each design.
Without them, set the Figma source as skipped in Sources and write no `acceptance-criteria.md`.

Target at least 20 Gherkin scenarios when the file has more than five frames or the design context
returns more than three distinct component groups; otherwise target at least eight.
