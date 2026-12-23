---
name: service-boundary-update
description: >-
  Update or create a service's `SERVICE_BOUNDARY.md` — the boundary of a
  service: what it owns and what it does not own. Detects major drift
  between the doc, the codebase, and an optional linked design doc;
  applies additive scope-item updates in place; prints a structured drift
  report. Works for both in-flight extractions and already-extracted
  standalone services. Trigger phrases include "update SERVICE_BOUNDARY.md",
  "refresh the service boundary doc", "propose service boundary updates for
  {service}", "sync the service boundary with the codebase", "create a
  SERVICE_BOUNDARY.md for {service}", or any automation that invokes the
  skill on a cadence with a single service path. Do NOT use this skill to
  update `SERVICE_EXTRACTION.md`; use the `service-extraction` status route.
paths:
  - "**/SERVICE_BOUNDARY.md"
  - .agents/service-doc-automation/**
metadata:
  id: 58e48902-8fc5-4cc1-8c88-8870dd391356
  version: 11
  product_area: SERVICE_EXTRACTION
---

# Service Boundary Doc Update

This skill keeps a service's `SERVICE_BOUNDARY.md` aligned with reality by
proposing only **major** scope changes — not class- or file-level churn.
Designed to run both ad-hoc (a human asks for a refresh) and non-interactively
(an automation invokes the skill with a single service path).

The skill **edits the file in place** and **prints a drift report**. It does
not commit, push, or open a PR. A wrapper (cron, automation, or a follow-up
human action) is responsible for any git or GitHub side effects, and may treat
any non-empty drift report as a signal to open a PR.

## Document scope

`SERVICE_BOUNDARY.md` is the **boundary of a service: what it owns and
what it does not own.** For services with an in-flight extraction it
doubles as the desired end-state; for already-extracted standalone
services it is just a current-and-future ownership declaration.

It is paired with up to two other docs that the skill never edits:

| Document                | When it exists                          | Owns                                                                                 |
| ----------------------- | --------------------------------------- | ------------------------------------------------------------------------------------ |
| `SERVICE_BOUNDARY.md`   | Always                                  | What the service should and shouldn't own.                                           |
| `SERVICE_EXTRACTION.md` | Only while extraction is in flight      | What lives in the service today, what's still in the monolith, current interactions. |
| Service design doc      | Optional; usually a Google Doc / Notion | Migration plan, per-feature blocker analysis, planned resolutions, rollout sequence. |

A service is treated as **standalone** when no `*-migrating` modules exist
under `<service>/`. In that case, `SERVICE_EXTRACTION.md` is not expected
and its absence is not a warning.

Reference docs to mirror in shape and tone:

- `retailers/SERVICE_BOUNDARY.md` — overall structure and in-flight preamble
  (also see `retailers/SERVICE_EXTRACTION.md` for the paired extraction doc).
- `email-sender/SERVICE_BOUNDARY.md`, `sessions/SERVICE_BOUNDARY.md`, and
  `payments/SERVICE_BOUNDARY.md` — preferred shape for **"What Does Not Live
  Here"** and the Authoritative Data closing disclaimer (adjacent /
  confusable ownership only; short examples in the disclaimer).

## Conciseness contract

`SERVICE_BOUNDARY.md` is loaded as orientation by other agents and humans
making scoping decisions. Keep additions terse:

- One bullet per scope item.
- One sentence describing the scope item; two only if a carve-out is essential.
- No class names, job names, entity names, or table names. Those belong in
  `SERVICE_EXTRACTION.md`'s feature blocks or in the design doc.
- No migration status. The boundary is timeless; "still in monolith" goes in
  `SERVICE_EXTRACTION.md`. Exception: a preamble may declare **occupancy is
  not ownership** (leftover tree code is not owned scope); do not strip it.
- Purpose must not restate Authoritative Data or claim tautological source-of-
  truth ownership for the service's own entities.
- **"What Does Not Live Here" is not a dependency inventory.** Only list
  adjacent product concerns a reader might wrongly assume this service owns
  (e.g. delivery for a messenger service, templates for an email-sender
  service). Do **not** enumerate every upstream domain that is replicated
  into or read by the service.
- **Authoritative Data closing disclaimer** — a short parenthetical of a few
  example foreign domains, not an exhaustive list of every replicated table
  or adapter package. Purpose may note upstream data is read via RPC /
  replication in one sentence; it must not inventory those domains.

If the skill notices the existing doc has slipped into class-level
enumerations **or** an exhaustive replicated-domain inventory under "What
Does Not Live Here" / the Authoritative Data disclaimer, surface this in
`WARNINGS`. Do **not** rewrite curated prose.

## When to use

- User asks to update / refresh / sync a service's `SERVICE_BOUNDARY.md`.
- User asks "what's drifted in `<service>`'s boundary doc?".
- An automation invokes this skill on a service path on a cadence.
- User asks to onboard a new service's `SERVICE_BOUNDARY.md` from scratch.

## Boundaries (not in scope)

If the user wants any of these, this is the wrong skill:

- **Updating `SERVICE_EXTRACTION.md`** → use the [extraction status playbook](../service-extraction/references/update-status.md).
- **Restructuring `SERVICE_BOUNDARY.md`** (renaming sub-sections, moving
  bullets between sections, rewriting prose) → surface as a `WARNINGS`
  entry; a human authors the diff.
- **Opening a PR.** The skill ends at "the file is updated and a drift
  report has been printed". `git add`, `git commit`, `git push`, and
  `gh pr create` are all wrapper responsibilities.
- **Inventing ownership.** The skill does not decide what a service
  should own. In update mode it applies the include/exclude rules
  already written in `SERVICE_BOUNDARY.md` to codebase evidence.

For the precise list of markdown content the skill never modifies, see
[What the skill never edits](#what-the-skill-never-edits).

## Inputs

- **Required**: a service directory path relative to the repo root (e.g.
  `crm/`, `retailers/`, `shipping/`).
- **Optional**: a lookback window for recent PRs (defaults to `30` days).

If the caller does not pass a service path, ask for one and stop.

## Workflow

### Step 1 — Detect mode and load context

Determine **doc mode**:

- **Update mode** — `<service>/SERVICE_BOUNDARY.md` exists.
- **Create mode** — `<service>/SERVICE_BOUNDARY.md` does not exist. Jump to
  Step 1a after also detecting migration mode.

Determine **migration mode** by inspecting the codebase:

- **In-flight extraction** — at least one `*-migrating` directory exists
  somewhere under `<service>/` (e.g. `retailers/retailers-migrating`).
  In this mode `SERVICE_EXTRACTION.md` is expected; its absence is a
  `WARNINGS` entry.
- **Standalone service** — no `*-migrating` directories under `<service>/`.
  In this mode `SERVICE_EXTRACTION.md` is **not** expected. Do **not**
  warn about its absence and do **not** reference it in the seeded
  preamble.

Use this shell to detect:

```bash
find <service> -type d -name "*-migrating" -maxdepth 5 | head -1
```

Always read for context, regardless of mode (do not edit them):

- `<service>/SERVICE_BOUNDARY.md` when it exists. In **update mode**, read
  it **before** any module inventory — preamble plus What Lives / Does Not
  Live Here are include/exclude rules, not a list to overwrite from dirs.
- `<service>/SERVICE_EXTRACTION.md` (if present).
- `<service>/README.md` (if present).

The skill always proceeds — there are no recency or open-PR guards. Manual
invocations should never be blocked. Defense against churn lives in:

- The noise filter (Step 3) — only MAJOR signals survive.
- The idempotence rule in Step 5 — never re-add a bullet that already exists.
- The wrapper, which decides whether to open a PR based on the drift report.

### Step 1a — Create mode (first-run authoring)

When `SERVICE_BOUNDARY.md` is missing, write a seeded draft to disk. Mirror
the overall structure of `retailers/SERVICE_BOUNDARY.md`. For **"What Does
Not Live Here"** and the Authoritative Data closing disclaimer, prefer the
shape of `email-sender/SERVICE_BOUNDARY.md`, `sessions/SERVICE_BOUNDARY.md`,
or `payments/SERVICE_BOUNDARY.md`.

Required sections of the new doc, in order:

1. Top-of-file blockquote. Content depends on **migration mode** detected
   in Step 1:

   - **In-flight extraction**: frame as the desired end-state and link to
     `SERVICE_EXTRACTION.md` for current-state.
   - **Standalone service**: frame as the current-and-future boundary.

   Include a `Reference:` link line **only when a real design doc URL is
   known** (passed in by the caller, or discovered in the README). If no
   URL is known, omit the line entirely — never write a placeholder
   like `<ADD DESIGN DOC URL>`. Surface the gap in `WARNINGS` instead.

2. `## Purpose`
3. `## What Lives Here` (with sub-headings grouping related sub-features)
4. `## What Does Not Live Here`
5. `## Authoritative Data`

#### Section authoring rules (create mode)

- **`## Purpose`** — Describe what the service does and any adjacent
  ownership carve-outs. Do not restate that the service is the source of truth
  for its own entities or data — put SoT claims only under Authoritative Data.
  Two short paragraphs max: what the service owns, then that upstream data is
  read via RPC/replication and is not mastered here. Do **not** name every
  upstream domain in that second paragraph.
- **`## What Lives Here`** — Sub-feature bullets for owned product areas,
  grouped under a few sub-headings. Same conciseness contract as above.
- **`## What Does Not Live Here`** — Only adjacent / confusable ownership
  boundaries: concerns that sit next to this service's product surface and
  that a reader might wrongly assume live here. Good examples: email-sender
  lists content generation and campaign orchestration (not "users" or
  "brands" merely because those records are read at send time); sessions
  lists retailer/brand profile and auth notifications. **Do not** walk
  replicated `Db*` entities, `replication/` packages, or event consumers
  and emit one bullet per upstream domain. Under-propose.
- **`## Authoritative Data`** — Bullets for domains this service masters.
  End with the standard closing disclaimer using a **short** parenthetical
  of a few example foreign domains (as in email-sender / sessions /
  payments), not an inventory of every replicated dependency.

#### Preamble templates

In each template below:

- The `> **Reference:** ...` line is **only** emitted when a real
  design-doc URL is known. Drop the line (and the preceding `>`
  separator) when no URL is available.
- `{EXTRACTION_LINK}` is a markdown link whose visible text is
  `SERVICE_EXTRACTION.md` (in code formatting) and whose target is the
  sibling file `./SERVICE_EXTRACTION.md`. Render it in the standard
  markdown link form when emitting the in-flight template.

In-flight extraction:

```text
> **This document describes the desired end-state of the {Name} Service.**
> It declares what the service should own and what it should not own when
> the extraction is complete. The service today does not yet fully match
> this boundary; in-flight migration status lives in {EXTRACTION_LINK}.
>
> **Reference:** {design-doc URL}
```

Standalone service:

```text
> **This document describes the boundary of the {Name} Service.**
> It declares what the service owns and what it does not own.
>
> **Reference:** {design-doc URL}
```

Do **not** add a sentence stating that there is no in-flight migration or
no `SERVICE_EXTRACTION.md`. The absence of those is the default for
standalone services and does not need to be called out in the doc.

Add a top-of-file marker comment immediately above the blockquote so reviewers
know the file was bot-seeded:

```text
<!-- Seeded by service-boundary-update on {date}. Review every bullet before merging. -->
```

#### Authoring inputs (priority order)

1. **`<service>/README.md`** — extract any "Service Boundaries", "What This
   Service Owns", "What This Service Does NOT Own", and "Key Dependencies"
   sections. These are the strongest signal because they were human-written.
   Example: `crm/README.md` has all three sections. Prefer README "Does NOT
   Own" items that describe adjacent product concerns; do not expand a
   README "Key Dependencies" list into a full "What Does Not Live Here"
   inventory.
2. **Linked design doc / Notion working doc** — the caller may pass a URL.
   Otherwise, try to discover one in the README. If reachable via the
   `user-google-docs` or `user-notion-official` MCP servers, fetch the
   top-level headings and use them to seed scope items, and emit the
   `> **Reference:** {url}` line in the preamble. If no URL is known,
   **omit the `Reference:` line entirely** (do not insert a placeholder)
   and surface the gap in `WARNINGS`.
3. **Codebase** — top-level service modules under `<service>/` and any
   `*-persistence` / `*-client` modules. Use these to seed **"What Lives
   Here"** (owned product areas) and **"Authoritative Data"** (one entry
   per owned `*-persistence` domain that names a clear domain). Replicated
   entities, adapter packages, and event consumers are evidence of
   _dependencies_, not of "What Does Not Live Here" bullets — only
   promote a foreign domain into that section when it is adjacent and
   confusable with this service's product surface.

After the file is written, continue to Step 6 to emit the drift report.
Skip Steps 2–5 in create mode.

### Step 2 — Build evidence inventory (update mode)

Operate **one zoom level above** class/file changes — at the granularity
`SERVICE_BOUNDARY.md` itself uses (sub-features and authoritative-data items).

**Parse the existing boundary doc first.** The doc is the ownership
filter; the tree is only evidence. Collect preamble instructions
(desired end-state vs occupancy, `occupancy-is-not-ownership`, "must not
add leftover modules"), **What Lives Here**, **What Does Not Live Here**,
and **Authoritative Data**.

Do not add a **What Lives Here** or **Authoritative Data** bullet the
preamble forbids or that already appears under **What Does Not Live
Here**. Honor whichever shape this file uses (desired-but-absent features
vs leftover code that must not stay).

Then collect:

1. **Top-level service modules** under `<service>/` (e.g. `crm/crm-*`,
   `retailers/retailers-*`) and their `*-migrating` counterparts. Directory
   names only. Map each module against the include/exclude rules above
   before treating it as a candidate.
2. **Recent merged PRs** in the configured lookback window (default 30 days)
   that touch `<service>/**` or `backend/backend-<service>*/**`:

   ```bash
   gh pr list --repo Faire/backend --state merged \
     --search "merged:>={date} {service}/ in:path" \
     --json number,title,url,files
   ```

   Filter to PRs that:

   - Add or delete a top-level module directory under `<service>/`.
   - Move a `Db*` entity across module boundaries that cross the service line.
   - Add or remove a `*-persistence` entity registration.

3. **Linked design doc / working doc** — fetch the URL from the front-matter
   blockquote of `SERVICE_BOUNDARY.md` (the `Reference:` line). If reachable
   via MCP, capture the top-level section headings. If not reachable, skip
   this signal and note the skip in `WARNINGS`.

### Step 3 — Apply the noise filter

Each candidate signal is labeled MAJOR (proposes a diff) or MINOR (skipped).
Apply the include/exclude rules parsed in Step 2 before this list.

#### MAJOR — propose update

- A top-level module exists in `<service>/` whose name maps to a sub-feature
  not represented in any BOUNDARY scope item (e.g. `crm-loyalty/` exists,
  "Loyalty" appears nowhere in the doc). Skip if Step 2's exclude rules
  already cover it (see MINOR).
- A scope item in BOUNDARY's "What Lives Here" no longer maps to any module
  path or design-doc section (entirely orphaned). Skip this signal when the
  preamble says occupancy is not ownership — desired ownership can outlive
  a matching module name.
- The linked design doc's top-level section list changed (added, removed, or
  renamed sections).
- An item moved between "What Lives Here" and "What Does Not Live Here"
  implicitly: e.g. all corresponding modules were deleted from `<service>/`
  and now live under another service tree.
- A new top-level `*-client` or `*-persistence` module appeared that names a
  clear authoritative-data domain not in the "Authoritative Data" list.
  Skip if Step 2's exclude rules already cover it (see MINOR).

#### MINOR — skip (noise)

- File or class additions, renames, or deletions inside an existing module.
- New `Db*` fields, endpoints, jobs, settings, consumers.
- Internal refactors, test changes, doc fixes.
- Module renames where the new name still maps to the same scope item via
  fuzzy match (e.g. `foo-api` → `foo-api-v2`).
- Replicated / adapter evidence alone (a new replicated `Db*` entity, a
  `replication/` consumer, or an upstream-domain package under the service
  tree) proposed as a "What Does Not Live Here" bullet. That section is not
  a dependency inventory; skip unless the domain is adjacent and confusable
  with this service's product surface (see [Conciseness contract](#conciseness-contract)).
- **Excluded by the existing boundary doc.** Do not add a **What Lives
  Here** or **Authoritative Data** item if the name is already under
  **What Does Not Live Here**, or the preamble says leftover tree code
  is not owned scope (`occupancy-is-not-ownership` or equivalent). A
  module under `<service>/` is then not, by itself, new owned scope.
  New scope may still match an existing **What Lives Here** item or a
  linked design-doc heading. Warn with a skipped-module count, not a list.

When in doubt, treat the signal as MINOR and skip it. Under-proposing is
better than churning the doc.

### Step 4 — Assign confidence labels

For each surviving MAJOR signal, assign a confidence label and a short
rationale:

- **high** — multiple corroborating signals (e.g. design-doc section change
  _and_ matching module addition, _or_ `SERVICE_EXTRACTION.md` explicitly
  tracks the feature _and_ recent module-creation PRs landed in the lookback
  window). For standalone services without a `SERVICE_EXTRACTION.md`,
  treat an explicit ownership claim in the service `README.md` as an
  equivalent corroborating signal. Will be applied as a real edit in Step 5.
- **medium** — single strong signal. Will be applied as a real edit in Step 5
  _and_ surfaced in `WARNINGS` as an open question.
- **low** — ambiguous. Not applied as an edit. Surfaced only under `WARNINGS`
  in the drift report.

Restructuring proposals (move between sections, rename a sub-section) are
always treated as **low** — never auto-applied. Surface them in `WARNINGS`
with the rationale and let a human author the diff.

### Step 5 — Apply additive edits to `SERVICE_BOUNDARY.md`

For each high- or medium-confidence proposal:

1. Re-check Step 2's include/exclude rules. Drop the proposal if it
   would add owned scope the existing doc already excludes.
2. Pick the most appropriate existing sub-section under "What Lives Here" /
   "What Does Not Live Here" / "Authoritative Data". Use the bullet style
   already in that sub-section (terse `- **Name** — description.` matches
   the existing pattern in the reference doc).
3. **Idempotence check**: search the entire doc for the proposed bullet's
   bolded scope-item name. If a bullet with that exact name already exists,
   skip the edit and emit nothing in the drift report for it (the doc is
   already correct).
4. Apply the edit by inserting the new bullet at the **end** of the chosen
   sub-section, preserving the section's existing trailing blank lines.

If a proposal cannot be cleanly mapped to an existing sub-section (e.g. a
genuinely new product area appeared), do **not** invent a new sub-section —
mark the proposal as low-confidence and surface it in `WARNINGS` for a human
to author.

The skill is strictly additive. See [What the skill never edits](#what-the-skill-never-edits)
for the full list of off-limits content.

### Step 6 — Print the drift report

After writing (or after deciding nothing needs writing), print a structured
report. This is the skill's machine-readable contract — wrappers parse it to
decide whether to open a PR.

```text
=== Service Boundary Drift Report: <service-root> ===
BOOTSTRAP:
  (file already existed)
WHAT_LIVES_HERE:
  + <bolded-name> (under "<sub-section>"; <confidence>) — <one-line rationale>
WHAT_DOES_NOT_LIVE_HERE:
  (no change)
AUTHORITATIVE_DATA:
  (no change)
WARNINGS:
  (none)
```

Rules for the report:

- The `BOOTSTRAP` block is always present. Write one of:

  - `(file already existed)` if Step 1 was a no-op.
  - `(created from template; in-flight extraction; SERVICE_EXTRACTION.md
present|missing)` if Step 1a created the file in a service with
    `*-migrating` modules.
  - `(created from template; standalone service)` if Step 1a created the
    file in a service with no `*-migrating` modules.

  A wrapper can treat anything other than `(file already existed)` as
  "this is a brand-new doc — open a PR even if every other block is
  `(no change)`".

- One block per top-level section (`WHAT_LIVES_HERE`, `WHAT_DOES_NOT_LIVE_HERE`,
  `AUTHORITATIVE_DATA`).
- Use `+` for added bullets. The skill never deletes or modifies existing
  bullets, so `-` and `~` are not emitted by this skill.
- If a section was unchanged, write `(no change)`.
- `WARNINGS` lists every low-confidence finding, every restructuring
  suggestion the skill refused to apply, every medium-confidence open
  question, and any structural issues (no design-doc URL was available
  so the `Reference:` line was omitted, doc has drifted into class-level
  enumerations, "What Does Not Live Here" or the Authoritative Data
  disclaimer has become an exhaustive replicated-domain inventory, etc.).
  Only warn about a missing `SERVICE_EXTRACTION.md` when **in-flight
  extraction** mode was detected (Step 1); for **standalone services** its
  absence is expected and must not appear under `WARNINGS`.

### Step 7 — Stop

The skill ends here. **Do not commit, do not push, do not open a PR.** A
wrapper (cron, automation) is responsible for those side effects. The wrapper
may treat any drift report whose blocks are not all `(no change)` as a
signal to open a PR with the in-place edits the skill already applied.

## Worked example

See [`references/worked-example.md`](references/worked-example.md) for a
concrete `retailers/` update-mode walkthrough (Faire Academy scope item).

## What the skill never edits

The skill only **appends** new bullets to existing sub-sections under
"What Lives Here", "What Does Not Live Here", or "Authoritative Data".
Everything else is off-limits:

- The top-of-file blockquote (preamble, `Reference:` line).
- `## Purpose`.
- Existing bullets, sub-section headings, or their ordering — even if
  they look stale.
- The closing paragraph that follows "Authoritative Data" (the
  "data owned by other services" disclaimer in the reference doc).
- Any restructuring (moving a bullet between sections, renaming a
  sub-section, adding a new sub-section).
- `SERVICE_EXTRACTION.md` and `README.md` files (always read-only here;
  `SERVICE_EXTRACTION.md` uses the [extraction status playbook](../service-extraction/references/update-status.md)).

If a narrative section or an existing bullet looks stale, surface it in
`WARNINGS` so a human can follow up.

## Idempotence and safety

- Running the skill twice in a row with no codebase changes must produce zero
  file changes. Test this before promoting changes to the skill.
- The skill must never delete, reorder, or rewrite existing bullets.
- The skill must never edit `SERVICE_EXTRACTION.md` or `README.md`.
- All ordering inside generated content is alphabetical, so reruns produce
  stable diffs (a wrapper will see the same `git diff` regardless of which
  proposal was generated first).
- The skill must never run `git`, `gh`, or any other side-effecting command
  beyond reading from the repo and writing to `SERVICE_BOUNDARY.md`.
