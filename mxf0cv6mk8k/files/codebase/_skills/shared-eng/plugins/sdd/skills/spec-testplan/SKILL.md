---
name: spec-testplan
description: >
  Generates end-to-end test specs (test-spec.md) from product and engineering documentation. Reads PRD/FRD/EDD and, when present, tasks.md for settings/flags and reconciliation gaps vs upstream specs. Forces all 12 prompt-table categories in Scope with grounded outcomes (specs plus mandatory frontend repo inspection every run: resolve frontend, read generate-test-cases.md, search routes/features for this feature before drafting scenarios). Documents flags/experiments from specs (including pre-Eppo keys) and uses Eppo when those keys already exist there. Invoked by /spec-testplan. Use when the user asks to generate a test spec, write test scenarios, or: translate functional specs, product requirements, acceptance criteria, design notes, and/or engineering design notes into a test spec.
metadata:
  product_area: AI_TOOLS
  id: aba2c22e-f002-4b2b-b32b-84f32da06940
  version: 11
---

Invoked by `/spec-testplan`.

# Test Spec Generator

Create a **test spec** document for Faire's staging site from spec-driven inputs.
Use the Notion template
[Default Test Spec Template](https://www.notion.so/faire/Default-Test-Spec-Template-1202efb5c25a807cb660fbbfb71279a6)
as style guidance, while enforcing the output contract below.

**Examples (good vs bad):** follow `references/test-spec-pattern-examples.md`
whenever copy could be ambiguous (titles, steps, FR section, OQ / assumptions).

**What the spec includes:** Step-by-step scenarios; isolated brand, retailer, and
product test data; and explicit setup (settings, environment, platform under test).
Scenarios should cover functional requirements, intersecting features or experiments,
and edge or error cases when the inputs call for them.

## Output file name

When **`test-spec.md`** lives **next to SDD artifacts** in `.specs/{id}/` (alongside
`prd.md`, `frd.md`, `edd.md`, `tasks.md`), write it as **`test-spec.md`**.

The file **must** begin with **line 1** = the H1 **`# Test spec: …`** (see **Output Format**).

Every successful run also writes a sibling **`seed-data.yaml`** in the same
directory (e.g. `.specs/{id}/seed-data.yaml`). It is the **machine contract**
between this skill and **`/data-seeding`** — `test-spec.md` stays
tester-facing, `seed-data.yaml` carries the same fixtures in a shape the
data-seeder consumes. **`spec_token`** fields on each fixture **start empty**
(`""`) and are **backfilled after `/data-seeding`** from `.env` (see
**`references/data-seeding-handoff.md`**). **`discover-faire-data-capabilities`** must succeed
before finalizing **`seed-data.yaml`** unless the user **explicitly waives**
degraded mode after an auth/S3 failure — see **`### Faire CLI capabilities`**
below. Schema, examples, and stub rules live in
**`references/data-seeding-handoff.md`**. If the user asks for a different
test-spec path or filename, write `seed-data.yaml` next to that file.

Optional YAML frontmatter **immediately after** that H1 (for SDD staleness checks via `spec-validate`): list
sources this doc was generated from, e.g. `prd.md`, `frd.md`, `edd.md`, and **`tasks.md`**
when that file was read for settings traceability.

```yaml
---
references:
  - prd.md
  - frd.md
  - edd.md
  - tasks.md
---
```

When frontmatter is omitted, continue directly after the H1 with the optional verbosity line (if any), then the **`##`** sections.

If the user asks for a different path or filename, follow their instruction.

## Output Format (Required)

**Line 1** must be **one H1 title** (`# Test spec: …`). When **`references:`** frontmatter is used,
place it **next**, starting on the line immediately below the H1 (opening `---`). After frontmatter
(if any) and the optional verbosity line, continue with the required **`##`** sections. Derive the title
from the PRD/FRD heading (e.g. `# PRD: Foo` → feature name **Foo**) or the clearest feature name across inputs.

**Title pattern (required):**

```markdown
# Test spec: {Feature name}
```

Use sentence case for `{Feature name}` unless the source docs use a proper noun or product name.

**Then** use this exact **`##`** section order:

1. `## Scope and Sources`
2. `## Accounts and Data Setup`
3. `## Environment Setup`
4. `## Test Plan`
5. `## FR Coverage`
6. `## Out of Scope`
7. `## Internal notes`

Optional **verbosity** one-liner — immediately **after** the closing `---` of frontmatter when frontmatter is present,
**otherwise** immediately **after** the H1 — then **`## Scope and Sources`** — see **Invocation (verbosity)** in `references/tone-and-readability.md`.

When drafting each top-level section, apply:

- **`## Scope and Sources`**, **`## Out of Scope`**, and **`## Internal notes`** —
  instructions in this file (**Section 1**, **Section 5**, and **Section 7** below), plus
  **Inputs**, **Prompt-Table Scenario Guidance**, and **Hard Rules §4** in this file.
- **`## Accounts and Data Setup`** — `references/data-setup.md` and, for the
  sibling `seed-data.yaml` artifact, **`references/data-seeding-handoff.md`**
- **`## Environment Setup`** — `references/environment-setup.md` and, for flags/experiments,
  **`references/experiments-and-rollouts.md`**
- **`## Test Plan`** and **`## FR Coverage`** — `references/scenario-generation.md`
  (**Gherkin**, **`tasks.md`**, Test Plan / FR Coverage bodies, Hard Rules §5) with
  `references/tone-and-readability.md` (Hard Rules §3) for step and table style.

Also use `references/prompt-table-test-case-suggestions.md` (see **Prompt-Table Scenario
Guidance** below) and `references/test-spec-pattern-examples.md` whenever copy
could be ambiguous.

## Inputs to Gather First

Read all available source artifacts before writing scenarios:

- `prd.md` (or PRD doc link)
- `frd.md`
- `edd.md`
- **`tasks.md`** — when present next to other SDD artifacts (e.g. `.specs/{id}/tasks.md`),
  **read it in full** before drafting scenarios. Follow **`references/scenario-generation.md`**
  (**`tasks.md` — cross-check** section).
- `acceptance-criteria.md`
- **`*.feature` / `gherkin-tests.feature`** (or other Gherkin under the project)—when
  present, **every** `Scenario:` / outline example must map to test scenarios or
  explicit **deferred** rows per `references/scenario-generation.md` (**Gherkin** section).
- User stories and acceptance criteria docs
- Any attached design notes, open questions/decisions, rollout notes, or experiment context
- **`references/cross-repo-grounding.md`** — **mandatory before drafting scenarios** (every run).
  Resolve the **`frontend`** repo, read **`generate-test-cases.md`**, and inspect routes/features
  tied to this spec so URLs, navigation, and surfaces are grounded—not guessed.
- **`references/experiments-and-rollouts.md`** — when **`tasks.md`** or FRD names flags or
  experiments, follow before finalizing **`## Environment Setup`** and variant-sensitive scenarios.
- `references/prompt-table-test-case-suggestions.md` — **12-category forced grid** with outcomes
  tied to specs + **`references/cross-repo-grounding.md`** (prompt-table applicability; **frontend**
  inspection every run)
- `references/test-spec-pattern-examples.md` (good/bad examples for titles,
  steps, glossary, FR section, assumptions)

**Critical:** If the docs are missing, pause and ask the user for at least one doc.

### Functional requirements (FRs)

Extract **numbered or labeled functional requirements** (e.g. `FR-1`, `FR3`, “FR:
…”) primarily from **`frd.md`**, and from **`prd.md`** when FRs are defined there
instead.

- Build a canonical **FR ID list** used consistently in scenarios and coverage tables.
- If the FRD is incomplete, FR IDs are ambiguous, or requirements are implicit: state
  **assumptions and gaps** in `## Scope and Sources`, use the best-available labels,
  and **do not invent FR text**—flag missing coverage explicitly in the FR coverage
  summary.

If a source is missing, continue with available inputs and list assumptions clearly.

### Cross-repo grounding (surfaces and flows)

**Every run:** treat **`references/cross-repo-grounding.md`** as the canonical instruction source.
Follow it to resolve `FRONTEND_ROOT`, read the frontend **`generate-test-cases.md`** (local or
remote fallback), search **`frontend`** for routes/components that match this feature, and reuse
`spec-explore` artifacts when available. Do **not** skip this pass because the FRD sounds
“backend-only”—still search for buyer/brand/admin surfaces that consume the change; document
**no matching routes** in **`## Internal notes` → Frontend inspection** only after a documented
good-faith search.

### Faire CLI capabilities (for `seed-data.yaml`)

**Every run — before `## Accounts and Data Setup` and before any `details:` in `seed-data.yaml`:**

1. Call **`discover-faire-data-capabilities`** (or the data-seeder **setup wrapper** that fetches CLI capabilities) **once**, so `/tmp/faire-cli/faire-cli-capabilities.json` (or the path the helper returns) is populated from the **canonical S3-backed** capabilities source. Do **not** invent parallel S3 paths.
2. **On success:** `seed-data.yaml` **must** include **`capabilities_source.fetched_from`** and **`capabilities_source.generated_at`** from that discovery output. **Do not** set **`capabilities_source.error`** on the default path. Every `fixtures.*[].details` field must map to **`templateSchemas.<entity>Template`** (or live in `notes:` when unmappable).
3. **On failure** (missing/expired **SSO**, **VPN**, `AccessDenied`, network, missing `faire` CLI, empty cache, or any error from `discover-faire-data-capabilities`): **stop and ask the user** — explain what failed (e.g. _run `faire sso`, connect VPN, install/update Faire CLI_) and **do not** treat `/spec-testplan` as complete. **Do not** emit a finalized **`seed-data.yaml`** or claim the quality checklist passes until capabilities succeed **or** the user **explicitly waives** S3-backed validation (see below).
4. **User waiver (optional):** Only if the user **clearly instructs** to continue without a successful fetch (e.g. _“emit degraded seed-data anyway”_), emit the **`seed-data.yaml` stub** per **`references/data-seeding-handoff.md`** (`capabilities_source.error`, best-effort `details:`, top-of-file warning) and document the degraded run under **`## Internal notes` → Bounding / traceability** (or **`### Data seeding`**).

**Invocation hint (for humans):** When running **`/spec-testplan`**, you can paste: _Run **`discover-faire-data-capabilities`** first; **`seed-data.yaml`** must have **`fetched_from`** + **`generated_at`** and no **`error`** unless I explicitly waive degraded mode._

### Experiments and rollouts

Experiment and flag **names** come from **`tasks.md`**, **`frd.md`**, **`prd.md`**, and **`edd.md`**.
The **new** experiment for this feature may **not** exist in **Eppo** yet at test-spec time—that
is expected; still document keys and **planned** variants from specs. Use **Eppo** when a key
**does** exist there (including **other** overlapping experiments found via the frontend
pass). Follow **`references/experiments-and-rollouts.md`**:

- List each flag/experiment in **`## Environment Setup`** with **how** testers set variants.
- Add **separate scenarios or steps** when **control vs treatment** behavior differs.
- If Eppo cannot answer (missing primary flag, tool down, no access), state gaps explicitly—do
  not invent assignment.

## Prompt-Table Scenario Guidance

Use **`references/prompt-table-test-case-suggestions.md`** as the canonical list of **12**
prompt categories (**§1–§12**). Coverage is **forced**: **every category appears** in **`## Scope and Sources`** with exactly one outcome—no silent skips.

**Applicability (especially logged-out vs logged-in, platforms, intersecting flags):** Use **`references/cross-repo-grounding.md`** (**Prompt-table applicability**) plus PRD/FRD/EDD/`tasks.md`.
Inspect **`frontend`** route/feature code **on every run** so outcomes are **grounded**
(e.g. category **7** requires checking auth/public routing—not guessing from FRD prose alone).

**Outcomes (pick one per category):**

- **`scenario`** — add at least one **`### Scenario`** in **`## Test Plan`**; before returning,
  list **`S#`** ids for that row in the Scope grid.
- **`N/A (grounded)`** — category does not apply; cite specs **and** (for categories with a
  **`frontend`** signal column when UI applies) what was checked or why code was unavailable.
- **`Deferred`** — blocked; state the blocker and what unlocks follow-up—use sparingly.

Link-heavy PRD/FRD material still belongs in **`## Out of Scope`** as links; the prompt-table grid
stays in **`## Scope and Sources`**.

## Hard Rules

### 4) Numeric and tax calculations

When the FRD specifies **formulas**, **tax/VAT lines**, **reconciliation**, or
**field relationships**, scenarios must include **explicit verification steps**
(expected relationships between exported or UI fields). If the FRD does **not** define
the math or edge cases, **document the gap** in **Scope → Assumptions / unknowns** or
**`## Internal notes` → Bounding / traceability**—do **not**
invent formulas.

### Section 1: Scope and Sources

Include:

- **Summary — two layers** (can be two short paragraphs):
  1. **Feature / product change:** what users or brands get (plain language; navigation
     entry points like **Orders → Payouts → Export CSV** when relevant). No API-only
     lead unless the audience is explicitly engineering-only.
  2. **What this spec validates:** environment (e.g. staging), boundaries, traceability
     to FR IDs **without** packing every edge case into the opening paragraph.
- Source list (PRD/FRD/EDD/**tasks**/feature files/docs used)
- **`Assumptions / unknowns`** — **plain language**: explain OQs as “product has not
  locked X yet”; say what testers should still do vs defer (e.g. column **relationships**
  vs absolute cents). Avoid unexplained jargon (`chargeableTaxItems[]`) unless you also
  define it once for the reader.
- **Prompt-table summary (12 rows, mandatory)** — categories **1–12** in **`references/prompt-table-test-case-suggestions.md`** order. For each row include:
  - **Category** (number + short title)
  - **Outcome** — exactly one of **`scenario`**, **`N/A (grounded)`**, **`Deferred`**
  - **Scenario ids** (e.g. S1, S2) — required when outcome is **`scenario`** (fill after Test Plan ids exist)
  - **Grounding** — spec/task pointer **and** **`frontend`** finding per **`references/cross-repo-grounding.md`** (**Prompt-table applicability**); every row cites what was checked in **`frontend`** or why **`frontend`** was unreachable / not applicable after inspection (**BE-only** with documented search)

Do **not** put **Bounding / traceability**, **Tasks vs PRD/FRD/EDD**, or **Frontend inspection**
in Scope—they belong in **`## Internal notes`** (see **Section 7**).

### Section 5: Out of Scope

Do **not** paste large excerpts from PRD/FRD/EDD.

Instead:

- Provide a **short bullet list** of links (Notion URLs and/or repo paths) to PRD,
  FRD, EDD, or other sources
- Add **one optional line per link** pointing to the relevant section (e.g. “see FRD —
  Out of scope / Non-goals”)
- Only include a **short quoted** fragment if a tester truly needs it on the page;
  prefer links

### Section 7: Internal notes

Place **`## Internal notes`** **last** (after **`## Out of Scope`**). This section holds
**traceability and agent grounding** so **`## Scope and Sources`** stays readable for
testers. Optional one-line lead:

> _Agent / traceability context—not required to run the full spec; optional when printing for external QA._

Include these **subsections** (use these exact third-level headings):

1. **`### Bounding / traceability`** — Test coverage follows the FRD (or named source);
   call out open questions (`OQ-*`), alpha FRD gaps, or Finance fixture dependency when they
   change how strictly numbers can be certified.
2. **`### Tasks vs PRD/FRD/EDD`** — When **`tasks.md`** was used: reconciliation when tasks
   named **settings, flags, or cases** absent from upstream docs (see
   **`references/scenario-generation.md`** — **`tasks.md` — cross-check**). Implementation
   gaps and extra controls tasks introduced belong here (not buried in Scope prose).
3. **`### Frontend inspection (mandatory pass)`** — Per **`references/cross-repo-grounding.md`**:
   **`FRONTEND_ROOT`**, whether **`generate-test-cases.md`** was read (local / remote /
   missing), search terms used, routes/components matched, **remote-only** / **blocked**
   disclosure, or **no matching routes** after a good-faith search.

## Generation Workflow

1. Parse requirements and **extract the FR list** from `frd.md` / `prd.md`.
   1b. If **`tasks.md`** exists: follow **`references/scenario-generation.md`**
   (**`tasks.md` — cross-check**): extract settings / flags / experiments and task-level
   cases; reconcile against PRD/FRD/EDD; carry gaps into **`## Internal notes`** (Tasks vs
   subsection) and **`## Environment Setup`**.
   1c. **Mandatory frontend grounding (every run):** follow **`references/cross-repo-grounding.md`** —
   resolve `FRONTEND_ROOT`; read **`generate-test-cases.md`** from **`frontend`** (local path,
   GitHub, or **`github-remote`** fetch); search **`frontend`** for routes, pages, and components
   matching this feature (use PRD/FRD/EDD/tasks keywords and EDD file paths when listed). Optionally
   read `.specs/{id}/.local/EXPLORATION.md` if present first. If **`frontend`** is not cloned,
   use remote fetch and note **remote-only** in **`## Internal notes` → Frontend inspection**.
   If the change appears backend-only, still run the search and document **no matching routes**
   there with the query terms tried—do not skip step **1c**.
   1d. For **flags / experiments** named in specs: follow **`references/experiments-and-rollouts.md`**
   — document keys and planned variants from specs first; use **Eppo** when keys exist there;
   document **pre-Eppo** or unavailable lookup in **`## Scope and Sources` → Assumptions /
   unknowns** or **`## Internal notes`** before locking **`## Environment Setup`**
   and variant-specific scenarios.
   1e. **Capabilities fetch (mandatory):** call
   **`discover-faire-data-capabilities`** once (or the data-seeder setup
   wrapper that populates the capabilities cache) and reuse the returned
   path (commonly `/tmp/faire-cli/faire-cli-capabilities.json`) for the rest
   of the run. Read **`commands`**, **`templateSchemas`**,
   **`entitiesInDataTemplate`**, and **`standaloneOnlyEntities`** for steps
   **8b** and **15b**. If the fetch **fails**, **stop** and prompt the user
   to fix auth/network/CLI (e.g. **`faire sso`**, VPN) — **do not** finalize
   **`seed-data.yaml`** with verified `details:` until discovery succeeds
   **unless** the user has **explicitly waived** degraded mode; then follow
   **`references/data-seeding-handoff.md`** stub rules only.
2. Convert requirements into candidate user workflows.
3. Read **`references/prompt-table-test-case-suggestions.md`** end-to-end.
4. **Prompt-table grid (forced):** For **each** of categories **1–12**, apply **`references/cross-repo-grounding.md`**
   (**Prompt-table applicability**) plus specs—draft outcomes (**`scenario`** / **`N/A (grounded)`** / **`Deferred`**)
   and grounding notes (logged-out vs auth-required, platforms, flags on surface, etc.). Grounding
   must reflect the **mandatory frontend pass** from step **1c**, not FRD guesses alone.
5. Finalize workflows from FRs and the grid: every **`scenario`** outcome needs a planned **`### Scenario`**;
   **link** bulky sources in `## Out of Scope` instead of duplicating prose.
6. Design isolated test data (brand/retailer/product tokens) per workflow; put static
   facts in setup tables; align **`Scenario(s)`** shorthand with the Test Plan legend.
   6b. If **Gherkin** (`.feature` or equivalent) is in inputs: enumerate every **`Scenario:`**
   / outline example; plan **`### Scenario <N>`** assignments and **append** each
   row to the bottom of the **`### Summary`** table in **`## FR Coverage`** per
   `references/scenario-generation.md` (**Gherkin** section)—**no silent omissions**.
7. Draft **line 1** as the **H1 title** (`# Test spec: {Feature name}`), optional **`references:`** YAML block **below** it when using frontmatter, then **`## Scope and Sources`**:
   two-layer summary, plain **Assumptions / unknowns**,
   **full 12-row prompt-table summary** (outcomes + grounding; **`S#`** column **TBD** until scenarios exist).
8. Draft **`## Accounts and Data Setup`** per `references/data-setup.md` (complete the
   Brands, Retailers, Products, and **Other entities** tables and `Scenario(s)` columns
   per that file; every row carries an **`FX-*`** Fixture id per the prefix table in
   `references/data-seeding-handoff.md`).
   8b. **Build the fixture catalog** for `seed-data.yaml` while drafting the
   tables: assign one `FX-*` id per row, capture per-fixture `details:` using
   only schema-valid fields and enum values from the cached
   `templateSchemas.<entity>Template` (step **1e**), and route any entity
   that is **not** in `entitiesInDataTemplate` to **`manual_setup:`** instead
   of **`fixtures:`**. When a tester-facing attribute does not map to a
   schema field, park it under `notes:` and surface the gap in **`## Internal notes`**. Maintain the `scenarios:` map in lockstep with the
   Test Plan **`S#`** ids.
9. Draft **`## Environment Setup`** per `references/environment-setup.md` and
   **`references/experiments-and-rollouts.md`** when flags or experiments apply.
10. Draft **`## Test Plan`**: per `references/scenario-generation.md` (including
    **`tasks.md`** cross-check when present, **Gherkin** inventory mapped to test scenarios;
    **no** `### Gherkin coverage` under Test Plan—traceability lives in **`## FR Coverage` →
    `### Summary`**) and
    `references/tone-and-readability.md` (Hard Rules §3); glossary **before** shorthand if
    needed → **shared pre-setup** (if repetitive) → scenarios with **reader-friendly
    titles**, consistent tables, surface-specific actions
    (`references/test-spec-pattern-examples.md`).
11. Tag each scenario with **FRs covered**; add numeric verification where FRD defines
    math; omit redundant **Goal** lines.
12. Build **`## FR Coverage`** per `references/scenario-generation.md`: **Summary** table +
    Legend (FR rows, then **Gherkin rows appended at the bottom of the same table** when
    applicable); add optional matrix only if needed; add **Beyond FR-###** bullets for API
    parity / EC / BR / other non-FR-row checks; reconcile gaps.
13. Draft **`## Out of Scope`** (link-first).
14. Draft **`## Internal notes`** last: **Bounding / traceability**, **Tasks vs PRD/FRD/EDD**
    (when **`tasks.md`** was used), and **Frontend inspection (mandatory pass)** — consolidate
    findings from steps **1b**, **1c**, and **1d**.
15. **Backfill** the Scope prompt-table **`S#`** column for every **`scenario`** outcome; run the quality checklist before finalizing.
    15b. **Emit `seed-data.yaml`** alongside `test-spec.md` per
    **`references/data-seeding-handoff.md`**: write the top-level keys
    (`spec_id`, `environment`, `use_case`, `persistence`,
    `capabilities_source`), the `fixtures` block built in step **8b**, any
    required `manual_setup` entries, and the `scenarios:` map keyed by
    Test Plan **`S#`** ids. Validate every `details:` field against the
    cached `templateSchemas.<entity>Template` from a **successful** step
    **1e**; set **`capabilities_source.fetched_from`** and
    **`capabilities_source.generated_at`**. **Do not** set
    **`capabilities_source.error`** unless the user **explicitly waived**
    degraded mode after an auth/S3 failure (then emit the **stub** + warning
    per **`references/data-seeding-handoff.md`**). Confirm every Accounts
    table row maps to an entry here, and every `FX-*` id appears in
    **`scenarios:`**.

## Quality Checklist (Must Pass Before Returning)

- The **first line** of the file is **`# Test spec: …`** (single H1); optional YAML **`references:`** frontmatter, when present, **follows immediately after** that H1 (not above it).
- All required sections exist (including `## FR Coverage`, **`## Test Plan`**, and
  **`## Internal notes`** — not legacy `## Scenario Catalog` for new specs).
- Every brand/retailer/product row in **`## Accounts and Data Setup`** has a
  valid **`FX-*`** id and required configuration; **Brand / Retailer / Product
  Token columns are empty** (`—`) at generation time — no invented `b_` / `r_` /
  `p_` strings (see **`references/data-setup.md`**). Product names are randomized and realistic.
- **`seed-data.yaml`** exists alongside `test-spec.md` (or next to a
  user-specified test-spec path) with `spec_id`, `environment`, `use_case`,
  `persistence`, `capabilities_source`, `fixtures`, and `scenarios` set
  (and `manual_setup` whenever any scenario requires a manual entity).
  On the **default** path, **`capabilities_source.fetched_from`** and
  **`capabilities_source.generated_at`** are set from a **successful**
  capabilities discovery and **`capabilities_source.error` is absent**.
  If **`capabilities_source.error`** is present, the user must have
  **explicitly waived** S3-backed validation after being prompted; document
  under **`## Internal notes`**.
- Every Accounts-and-Data-Setup row (brand / retailer / product / other
  entity) has an **`FX-*`** Fixture id matching an entry in
  `seed-data.yaml`; every `FX-*` id in `seed-data.yaml` appears in at
  least one `scenarios:` value.
- Every `details:` field in `seed-data.yaml` maps to a property in the
  matching `templateSchemas.<entity>Template`, **or** is parked under
  `notes:` with a written justification.
- Entities listed in `standaloneOnlyEntities` (collections, catalogs,
  employees, idvRetailer, task, …) are under `manual_setup:`, never
  `fixtures:`. The Other-entities table marks the same rows as
  `manual_setup`.
- If `capabilities_source.error` is set in `seed-data.yaml`, the run was
  **explicitly user-waived** after an auth/S3 failure; **`## Internal notes`** documents the degraded run and the file carries the
  required top-of-file warning comment per **`references/data-seeding-handoff.md`**.
- **Canonical FR list** is consistent across Scope, scenarios, and FR Coverage.
- When **`tasks.md` exists:** satisfy **`references/scenario-generation.md`**
  (**`tasks.md` — cross-check**): every **setting / flag / experiment** named there appears
  in **`## Environment Setup`** (or is explicitly marked N/A with reason); **cases or
  controls in tasks** missing from PRD/FRD/EDD are **called out in `## Internal notes` → Tasks vs PRD/FRD/EDD**
  (not silently ignored); when experiments apply, **`references/experiments-and-rollouts.md`** is satisfied
  (variants called out, **pre-Eppo** / no-Eppo-yet called out in **Scope → Assumptions / unknowns** or **Internal notes**, or other gaps stated).
- **`references/cross-repo-grounding.md`** mandatory pass: **`generate-test-cases.md`** read from
  **`frontend`** (local or remote); route/feature search performed for this spec **or** **`## Internal notes` → Frontend inspection**
  documents **remote-only**, **no matching routes** (with search terms), or **blocked** with reason.
  Skipping **`frontend`** inspection without one of those disclosures fails the checklist.
- Every scenario lists **`FRs covered`**; if a **coverage matrix** is present, each
  checkmark aligns with **`FRs covered`**. If the matrix is **omitted**, the **Summary**
  table + per-scenario tags must still fully justify coverage.
- **FR Coverage Summary** accounts for every FR from sources or explicitly flags gaps;
  **Legend** (S1 = Scenario 1, …) matches Accounts **`Scenario(s)`** columns.
- **Beyond FR-###** (or equivalent) lists any deliberate checks not represented as FR
  rows (API parity, EC-_, BR-_, optional paths) with scenario pointers.
- **Glossary** exists before first use of **Col N** / unexplained spec shorthand in
  titles or steps (when such shorthand is used).
- Scenario **titles** pass the “new reader” bar (`references/test-spec-pattern-examples.md`).
- **No** scenario uses only floating **`Assertions:`** bullets — each has an **After
  shared pre-setup** + **Step** table (even one row).
- **Goal** lines are omitted when redundant; **Note** used for OQ / reproducibility /
  escalation where needed.
- Setup tables contain configuration facts; scenarios do **not** duplicate them in
  Preconditions without need.
- **Shared pre-setup** is used when the same long sequence repeats across scenarios.
- Verbosity matches **Invocation (verbosity)** in `references/tone-and-readability.md`
  (compact vs expanded); compact specs avoid per-column busywork when one assertion row
  suffices.
- Step **actions** name the surface (browser vs **row 1** of `.csv` in Excel/Numbers/Sheets).
- Every scenario names the **`FX-*`** fixtures it uses; when step text needs a
  raw `b_` / `r_` / `p_` value, it must come from **`/data-seeding`** output (or
  a backfilled Accounts table), not from invented placeholders at generation time.
- Step/assertion rows have clear expected results (observable behavior, text, visual
  state, URL state, or export content).
- **Prompt-table grid:** **all 12** categories (**§1–§12**) appear in **`## Scope and Sources`** with an outcome
  (**`scenario`** / **`N/A (grounded)`** / **`Deferred`**) and **grounding** (specs + **`frontend`** findings per **`references/cross-repo-grounding.md`** on every run).
- Every **`scenario`** outcome lists **`S#`** ids that exist in **`## Test Plan`** and maps real coverage (not Scope-only).
- **`N/A (grounded)`** rows cite why—not vague “not relevant”; **`Deferred`** rows cite the blocker.
- **`## Out of Scope`** is link-first, not a dump of EDD/PRD text.
- When FRD defines calculations, scenarios include verification steps **or** gaps are
  stated in **Scope → Assumptions / unknowns** or **`## Internal notes` → Bounding / traceability**.
- Scenarios are parallel-safe and independent (`references/scenario-generation.md`,
  **Hard Rules §5**).
- When **Gherkin** inputs exist: **every** source **`Scenario:`** / outline example appears
  as an **appended row** at the bottom of the **`### Summary`** table under **`## FR Coverage`**
  (same table as FRs), mapped to scenario ids from the **Legend** (**`S1`**, **`S2`**, …) or
  **`Deferred — …`** with an allowed rationale—re-count matches the `.feature` file. **No**
  standalone **`### Gherkin coverage`** subsection under **`## Test Plan`**.

If any checklist item fails, revise the spec before returning it.

## Reference documents (read order)

1. `references/tone-and-readability.md` — **Goal**, **Invocation (verbosity)**, **Hard
   Rules §3** (Test Plan design).
2. This file — **Output format** list, **Inputs**, **FR extraction**, **Prompt-Table
   Scenario Guidance**, **Hard Rules §4**, **Scope** / **Out of Scope** / **Internal notes**
   templates, **Generation Workflow**, **Quality Checklist**.
3. `references/data-setup.md` — **`## Accounts and Data Setup`** (Hard Rules §1–§3,
   table templates including the **Fixture** column and **Other entities**).
   3b. `references/data-seeding-handoff.md` — **`seed-data.yaml`** schema, `FX-*`
   fixture ids, capabilities fetch, and degraded-run handling.
4. `references/environment-setup.md` — **`## Environment Setup`** (MCP tools, test
   environment body).
5. `references/cross-repo-grounding.md` — **mandatory every run:** **`frontend`**
   **`generate-test-cases.md`**, route/feature search, optional **`spec-explore`** reuse,
   **Prompt-table applicability** (12-row grounding).
6. `references/experiments-and-rollouts.md` — flags from specs (including **pre-Eppo**),
   frontend overlap for web UI, **Eppo** when keys exist there (or explicit gaps).
7. `references/scenario-generation.md` — **`## Test Plan`** and **`## FR Coverage`**
   bodies, **Hard Rules §5** (parallel-safe scenarios), **Gherkin** full inventory when
   `.feature` inputs exist, **`tasks.md` — cross-check** when that file exists.
8. `references/prompt-table-test-case-suggestions.md` — read every time; apply **Prompt-Table Scenario Guidance** above.

Also keep `references/test-spec-pattern-examples.md` open for ambiguous copy
(titles, steps, glossary, FR section).
