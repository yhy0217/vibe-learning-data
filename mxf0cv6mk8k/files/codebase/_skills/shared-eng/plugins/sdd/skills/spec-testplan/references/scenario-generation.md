When drafting **`## Test Plan`** and **`## FR Coverage`** in the generated spec, follow
this file together with `references/tone-and-readability.md` (Hard Rules §3). When
**`tasks.md`** exists in the spec directory, also follow **`tasks.md` — cross-check**
(below) for settings traceability and gaps vs PRD/FRD/EDD.

**Terminology:** In source specs, **`EC-*`** ids denote **edge cases** (error paths,
failure modes, empty/timeout states, resilience) from the FRD/EDD, distinct from core
**`FR-*`** rows. **`BR-*`** denotes **business rules** when the docs label them that way.

## Gherkin (`.feature`) — full scenario inventory

When inputs include **Gherkin**—typically **`*.feature`** / **`gherkin-tests.feature`**, or
fenced **gherkin** code blocks in EDD/AC/project docs that declare **`Scenario:`** /
**`Scenario Outline:`** lines—treat that file as a **mandatory checklist** for
Test Plan breadth. **Do not drop Gherkin scenarios silently.**

1. **Parse:** Enumerate every distinct **`Scenario:`** title. For **`Scenario Outline:`**,
   count **each row** of **`Examples`** (and any data tables) as its own traceability
   row. **`Background:`** is not a scenario; **`Rule:`** / **`Example:`** (Gherkin 6) count
   like scenarios if they express a separate executable case—use judgment aligned with
   the source file’s intent, but **err on the side of listing** rather than merging
   unknowns.
2. **Cover or defer (no orphans):** For **each** enumerated row, the generated spec must
   either:
   - Assign **one or more** **`### Scenario <N>`** sections whose **Step /
     Action / Expected Result** tables carry the same **Given / When / Then** intent in
     tester-executable language (tokens, URLs, surfaces per tone rules), **or**
   - Mark the row **`deferred`** in the traceability table with a **one-line rationale**
     that points to **`## Scope and Sources`** (assumptions), **`## Out of Scope`**, or
     explicit **tooling** (e.g. fault injection, clock control) named in sources.
     **Deferred** is only for cases **sources** mark out-of-scope / Phase 2, or **execution
     is impossible** without named eng support—**not** for convenience.
3. **Gherkin rows in the same table as FR coverage** (required when any Gherkin input
   exists): **Do not** add a separate **`### Gherkin coverage`** subsection under
   **`## Test Plan`**. Instead, extend the **`### Summary`** table under **`## FR Coverage`**:
   keep **all FR rows first** (same columns as today), then **append one
   table row per parsed Gherkin scenario / outline example** at the **bottom** of that
   same table. Reuse the three Summary columns as follows:
   - **FR ID** column: stable refs **`GH-001`**, **`GH-002`**, … in source-file order (or
     match the **#** you used while parsing). FR rows stay **`FR-*`** as today.
   - **What it means** column: for Gherkin rows, lead with **`Gherkin:`** then the **exact
     `Scenario:`** title (and optional `(feature-file.feature)` or section tag in
     parentheses). One line; no multi-paragraph paste.
   - **Primary scenario(s)** column: **`S1`**, **`S2`**, … (Legend applies to both FR and
     Gherkin rows). Use **`Deferred —`** plus a one-line rationale when the row is
     deferred (no separate Status column required). When covered, list scenario ids only
     (same as FR rows).
     **Every** parsed Gherkin row appears **exactly once** in these appended rows.
4. **Split vs merge:** Prefer **one Gherkin scenario → one `### Scenario <N>`**
   when **Then** outcomes or setup differ. **Merging** multiple Gherkin titles into one
   scenario is allowed **only** when the flows are the same aside from wording or
   trivial data; in that case the **Summary** table still lists **each** Gherkin title on
   its own **appended** row, all pointing at the **same** scenario id (**`S1`**, **`S2`**, … per the **Legend**), and the combined scenario
   **`Note:`** lists the bundled Gherkin names.
5. **Cross-check before returning:** Re-read the `.feature` file (or pasted Gherkin) and
   confirm the table row count matches the source scenario count (± outlines). If a
   mismatch remains, revise the Test Plan or table until it clears.

## `tasks.md` — cross-check (when the file exists)

When **`tasks.md`** is present next to other SDD artifacts (e.g. `.specs/{id}/tasks.md`),
read it **in full** before drafting **`## Test Plan`**, **`## Environment Setup`**, and
**`## FR Coverage`**. Implementation tasks often name **settings**, **feature flags**,
**experiments**, **repos**, and **acceptance criteria** that are not copied verbatim into
PRD/FRD/EDD. Reconcile explicitly:

1. **Extract** from `tasks.md` (task tables, **Description**, **Acceptance criteria**,
   **Scope boundaries**, group headers):
   - **Settings / flags / experiments** — any named control (e.g. “Gate on
     `{SETTING_NAME}`”, Faire Settings keys, Eppo experiment ids, rollout language).
   - **Distinct test-relevant cases** — task-level ACs, error paths, gating order
     (e.g. DB before API), or **Implements FRD** / **Implements EDD** rows that imply a
     verification not spelled out in the narrative specs.

2. **Compare to PRD / FRD / EDD:** For each extracted **setting value** or **case**,
   check whether PRD, FRD, or EDD **mentions or clearly implies** it. When **`tasks.md`**
   contains a **setting, flag, experiment, or scenario** that **does not appear** in those
   upstream artifacts, **do not drop it** from the test spec—treat it as **implementation
   source-of-truth**. Document the gap under **`## Internal notes` → Tasks vs PRD/FRD/EDD**
   (e.g. a short bullet list: what tasks added or specified that upstream docs did not).
   Ensure **`## Environment Setup` → Settings** lists every **non-data**
   control the tester must use that appears in `tasks.md`, even if only tasks named it.

3. **Reverse check (optional but recommended):** If PRD/FRD/EDD define an **FR, EC, BR,
   or rollout** with **no** task row or pointer in `tasks.md`, still cover it from the
   upstream specs; note **upstream-only** vs **tasks-aligned** traceability in
   **`## FR Coverage`** or Scope when it affects confidence.

4. **Frontmatter:** When `tasks.md` was used, include **`tasks.md`** in YAML
   **`references:`** at the top of `test-spec.md` so **`spec-validate`** staleness checks
   account for it.

If `tasks.md` is missing, continue from PRD/FRD/EDD/Gherkin only—do not require it.

## Hard Rules

### 5) Scenarios must be parallel-safe

Scenarios must be independently runnable:

- No dependencies between scenarios
- No shared mutable account state across scenarios
- If a scenario mutates state in a way that could affect other runs, allocate
  dedicated **`FX-*`** fixtures (or isolated accounts) for that scenario
- Prefer isolated account sets per scenario when in doubt

Note:
Settings can be toggled for a specific user session with Faire Dev Tools, so
session-only setting differences do not violate parallel safety.

### 6) Scenarios must declare their fixtures (`FX-*`)

Every `### Scenario <N>` that depends on seeded **or** manual data must declare
the fixtures it consumes using the `FX-*` ids defined in **`## Accounts and Data Setup`** (per **`references/data-setup.md`** Hard Rule §3 and
the prefix table in **`references/data-seeding-handoff.md`**).

This is mandatory whenever the scenario uses any entity beyond an obvious
primary brand or retailer — including **products**, **orders**, **conversations**,
**collections**, **catalogs**, or any other entity surfaced in the **Other
entities** table:

- Each scenario lists every `FX-*` id it touches in its **`Fixtures:`** bullet
  (see Section 4 below). Brands and retailers identified by **Primary actor**
  may be omitted from `Fixtures:` only when the **`FX-*`** is unambiguous from
  that actor line. Products / orders / conversations / manual entities **must
  always** appear under **`Fixtures:`**.
- Every `FX-*` id named in any scenario also appears in
  **`seed-data.yaml`** under either **`fixtures:`** (CLI-seedable) or
  **`manual_setup:`** (otherwise), and shows up under the matching `S#` key
  in the **`scenarios:`** map.
- Scenarios that need orders, conversations, collections, or other
  non-brand/retailer/product data must reuse an existing `FX-*` from the
  **Other entities** table or declare a new one — never refer to those
  entities by free-text description alone.

Scenarios that need **no** seeded or manual data (e.g. logged-out marketing
pages) omit the `Fixtures:` bullet and are simply absent from
`seed-data.yaml`'s `scenarios:` map.

### Section 4: Test Plan

Order of subsections (when applicable):

1. **`### <Glossary title>`** — column / term reference (required if scenarios use
   **Col N**, **EC-\***, or similar shorthand in titles or steps). Plain-language second
   column.
2. **`### Shared pre-setup`** — Step / Action / Expected Result table (optional but
   typical when flows repeat).
3. **`### Scenario <N>: <reader-friendly title>`** — see Hard Rules §3 for skeleton,
   titles, goals, and step writing.

**Non-functional requirements and edge cases (in the Test Plan, not only appendices):**
When **`frd.md`**, **`edd.md`**, or **`prd.md`** call out **non-functional** expectations
(accessibility, keyboard/focus, localization called out for QA, security or privacy
spot checks that are explicitly in scope, performance only when observable in the product per
docs) or **edge / resilience** rows (**`EC-*`**, or similar **`BR-*`** that require
execution, not just a table footnote), **cover them with real scenarios** (or a clearly
labeled step group inside a scenario) so a tester can run them without hunting a
separate “Beyond” list. If the sources mark an EC/NFR as **out of scope** or **Phase 2**,
do **not** invent scenarios—record the gap in **`## Scope and Sources`**, **`## Internal notes`**, or
**`## Out of Scope`** instead.

For each scenario:

#### `### Scenario <N>: <outcome a new reader understands>`

- **Primary actor (brand or retailer):** name the **`FX-*`** fixture (e.g.
  **FX-B1**, **FX-R1**). **Do not** invent `b_` / `r_` / `p_` tokens in **`## Accounts and Data Setup`**; at execution time the tester uses the **`/data-seeding`**
  `.env` (or backfilled token columns) to resolve each **`FX-*`** to a runtime token
  and credentials. When a step truly needs the literal token (e.g. admin2 URL),
  say **“use the brand token for `FX-B1` from `.env` / Accounts table”** rather
  than embedding a fake `b_` string at **`/spec-testplan`** generation time.
- **FRs covered:** explicit list of **FR IDs** this scenario validates. When the run is
  driven partly or wholly by an **`EC-*`**, **`BR-*`**, or a sourced **NFR**
  (accessibility, analytics contract, etc.), put those ids or a short plain-language
  **NFR** label **on this same line** next to FR ids (e.g. `FR-003, EC-002` or
  `FR-003, Accessibility NFR (FRD)`). Every material EC/NFR/BR exercised in the step
  table should appear here so **`## FR Coverage`** and Accounts **`Scenario(s)`** stay
  aligned.
- **Accounts/data used:** only when not obvious from Primary actor — explicit
  **`FX-*`** list and/or `.env` variable names (`BRAND_1_TOKEN`, …) when helpful.
- **Fixtures:** required when the scenario uses any **product**, **order**,
  **conversation**, **collection**, **catalog**, or other entity beyond
  brand/retailer; flat list of **`FX-*`** ids from **`## Accounts and Data Setup`** (e.g. `FX-B1, FX-R1, FX-P1, FX-O1`). The list must match the
  scenario's row in **`seed-data.yaml`**'s **`scenarios:`** map (Hard Rules
  §6).
- **`Goal:`** — include **only** when it adds something the title and table do not.
- **`Note:`** — OQ caveats, reproducibility (“only if QA can seed …”), escalation to
  Finance/PM, optional paths.
- **Preconditions:** only facts **not** already in setup tables. If none, omit or use
  **`None (see Accounts and Data Setup)`**.

Then provide steps in a **Step / Action / Expected Result** table (expanded **or**
compact per **Invocation (verbosity)** in `references/tone-and-readability.md`). **Do not** use assertion-only bullets as the sole “steps” for
some scenarios and tables for others — stay consistent.

Step writing requirements:

- Match **verbosity mode** (expanded vs compact) from **Invocation (verbosity)** in
  `references/tone-and-readability.md`
- Expected result must include observable UI behavior, text, state, or export content
- Use exact URLs where relevant; include real tokens **only** when pasted after
  seeding (never invent `b_` / `r_` / `p_` placeholders at spec generation time).
- When search/navigation depends on a product, name the product **and** its
  **`FX-P*`** id; after **`/data-seeding`**, substitute the **`PRODUCT_*_TOKEN`**
  from `.env` where a raw token is required.
- Name the **surface** (browser vs spreadsheet row 1 vs API doc) — see Hard Rules §3

### Section 5: FR Coverage

This section provides traceability from functional requirements to tests (and, when
Gherkin inputs exist, **Gherkin scenarios on the same Summary table**, appended after FR
rows—see **Gherkin** section above).

1. **`### Summary`** (required): table with **one row per FR** from the canonical list,
   **then** (when `.feature` / pasted Gherkin is in scope) **one appended row per Gherkin
   scenario / outline example** at the **bottom** of the **same** table—do not use a
   second table or a **`### Gherkin coverage`** heading. Columns:
   - **FR ID** — `FR-*` for requirements; **`GH-*`** refs for appended Gherkin rows (see
     Gherkin §3).
   - **What it means** — plain language for FRs (and “see Glossary” when Col N appears);
     for Gherkin rows, **`Gherkin:`** + scenario title per Gherkin §3.
   - **Primary scenario(s)** — use a **Legend** above the table (**S1** = Scenario 1,
     …) so shorthand matches Accounts `Scenario(s)` columns; applies to **both** FR and
     Gherkin rows. Deferred Gherkin: **`Deferred — …`** in this column.

2. **Coverage matrix** (scenario × FR, checkmarks): **optional**. Prefer **summary
   only** when per-scenario **`FRs covered`** already documents intent—reduces
   duplication and drift. Add the matrix when the team explicitly wants dense
   traceability (e.g. full release audit).

3. **`Beyond FR-###` (or equivalent heading)** — use for checks that are **not** rows in
   the FR summary **and** are best listed as audit extras: optional **API parity** with
   the Portal, **deferred** EC/NFR work, tooling-dependent injection, or follow-ups
   **after** S&A / eng handoff. **Do not** park in-scope **`EC-*` / NFR / `BR-*`** coverage
   here **only**—those must appear as **scenarios** (with ids on **`FRs covered:`**) when
   the sources require them for this release. For anything listed under **Beyond FR**,
   still name the **Scenario N** (or “not yet automated”) so traceability stays explicit.

**Flag any FR with zero scenarios** in the summary or in Scope (assumptions) and add or
justify the gap.
