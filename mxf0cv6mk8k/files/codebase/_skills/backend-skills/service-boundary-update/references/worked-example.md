# Worked example — retailers update mode

Concrete walkthrough on `retailers/` (in-flight extraction; update mode).

**Discovery (Step 2):**

- `retailers/retailers-faire-academy/` directory exists.
- "Faire Academy" appears nowhere in `retailers/SERVICE_BOUNDARY.md`.
- `retailers/SERVICE_EXTRACTION.md` has a `### Faire Academy` block listing
  the modules, jobs, and entities.

**Classify (Step 3):** MAJOR — "a top-level module exists in `<service>/`
whose name maps to a sub-feature not represented in any BOUNDARY scope
item".

**Confidence (Step 4):** **high** — two corroborating signals
(`SERVICE_EXTRACTION.md` explicitly tracks the feature _and_ the module
directory exists).

**Apply (Step 5):** under `## What Lives Here` → `### Retailer Engagement &
Data` (most-similar sub-section), append:

```markdown
- **Faire Academy** — In-product education for retailers (chapters,
  guides, and per-user progress).
```

**Drift report (Step 6):**

```text
=== Service Boundary Drift Report: retailers/ ===
BOOTSTRAP:
  (file already existed)
WHAT_LIVES_HERE:
  + Faire Academy (under "Retailer Engagement & Data"; high) — module
    retailers-faire-academy/ exists; SERVICE_EXTRACTION.md tracks it.
WHAT_DOES_NOT_LIVE_HERE:
  (no change)
AUTHORITATIVE_DATA:
  (no change)
WARNINGS:
  (none)
```

A second run with no codebase changes produces zero file changes (the
idempotence check in Step 5 finds the existing `**Faire Academy**`
bullet and skips).
