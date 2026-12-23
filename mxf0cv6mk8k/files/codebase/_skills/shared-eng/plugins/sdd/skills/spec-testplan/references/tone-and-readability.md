## Goal

Produce a test spec that a human tester can execute end-to-end without extra context.
The final document must be complete, deterministic, and use **isolated test data**
(brand/retailer/product tokens) so scenarios do not interfere with each other when
run independently.

**Invocation (verbosity):** If the user asks for **compact**, **report-style**, or
**minimal steps**, use consolidated steps, compact tables, and shared pre-setup (below).
If they ask for **audit**, **full trace**, or **granular steps**, use expanded tables with
one observable action per row.

If neither is specified: default **compact** for **repetitive** flows (exports, reports,
column checks, bulk downloads). Default **expanded** when **any** of these is true: there
is **no** prior test spec for this feature in the inputs; PRD/FRD/EDD marks **high
risk** or calls out money, tax, compliance, auth, PII, or irreversible writes; the flow
spans **more than one** tester-visible surface or **more than one** actor type; docs name
**CUJs** you touch; or the flow depends on **third-party systems** (payments, tax, order fulfillment, sign up flows, etc.).

**Optional doc header:** **Line 1** must be the H1 title per **`SKILL.md` → Output Format**
(`# Test spec: {Feature name}`). Optional YAML **`references:`** frontmatter may follow **below** the H1.
You may add a single verbosity line **immediately after** the closing `---` of frontmatter when frontmatter exists,
**otherwise** immediately **after** the H1 (before `## Scope and Sources`), e.g.
`**Verbosity:** Compact for export/column checks.` — so readers know step density before they
open the Test Plan.

## Hard Rules

### 3) Test Plan design: titles, glossary, steps, goals, consistency

Each scenario (or logical test case within a group) must represent **one clear
verification intent**. Do **not** combine unrelated checks—e.g. split **invariant
column presence** from **setting-gated column presence** into separate scenarios or
clearly labeled subsections with their own compact tables.

#### Section name

Use **`## Test Plan`** (preferred). **`## Scenario Catalog`** is a legacy alias only—
do not use it in new specs.

#### Glossary before shorthand

If scenarios, FR text, or setup use **numbered columns** (`Col 1`), **EC-\*** ids, or
other spec shorthand **before** plain language exists in the doc, add **`### New
columns reference`** or **`### Glossary`** **once** under `## Test Plan`, **before**
`### Shared pre-setup`. Each row: spec id → **plain-language meaning** (+ optional FR
pointer). Scenario **titles** must be understandable to someone **new** to the
feature—use business words (“tax on commission”, “retailer VAT number”) in titles;
reserve **Col N** for tables, steps, and FR traceability after the glossary.

#### Shared pre-setup

When the same steps repeat in every scenario (e.g. log in → navigate → set date range
→ export), define **`### Shared pre-setup`** once under **`## Test Plan`** (after the
glossary, before scenario-specific content). List those steps in a **Step / Action /
Expected Result** table. Scenario-specific sections should start with **`After shared
pre-setup`** (same heading text everywhere) and only include what differs.

#### Step tables — name the surface

- **Expanded mode:** one observable **action** per row; one **expected result** per row.
  Do not merge unrelated actions into one row in this mode.
- **Compact mode (default for repetitive export/report UI):** one row per **logical**
  assertion. Do **not** create one step per column when one row describes the expected
  set.

**Human-specific actions** — avoid vague verbs (“inspect”, “verify”) without naming
where:

- For **CSV / exports:** say **row 1** = headers; say open the downloaded **`.csv`**
  in **Excel**, **Numbers**, or **Google Sheets** when checking file content.
- For **web:** say the **screen**, **panel**, or **URL** the tester should see.

Bad (expanded): one row that says “Search for products A and B and add both to cart” —
split into separate rows.

Good (compact): one row that states the full expected column set instead of fifteen
near-duplicate rows.

See `references/test-spec-pattern-examples.md` for side-by-side bad/good rows.

#### Goals, notes, and consistent skeleton

- **`Goal:`** — **omit** when the scenario **title** plus **FRs covered** plus the step
  table already state the outcome (avoids triple repetition). Keep a **`Note:`** for
  OQ/open-question caveats, “only if QA can reproduce”, Finance fixture escalation, etc.
- **Every scenario** uses the **same** skeleton: **Primary actor** (or brand/retailer
  tokens as needed), **FRs covered**, optional **Note**, then **`After shared
pre-setup`**, then a **Step / Action / Expected Result** table — **even for a single
  assertion**. Do **not** leave free-floating `**Assertions:**` bullets as the only
  “steps” for some scenarios and tables for others.

For each scenario:

- Specify which brand/retailer token to use (and reference setup tables).
- Include precise navigation targets when relevant:
  - Example storefront: `https://www.staging.faire.dev/brand/b_xxxxxxxxxx`
  - Example product page: `https://www.staging.faire.dev/product/p_xxxxxxxxxx`
  - Example search instruction:
    `Search for "<random product name>" from brand b_xxxxxxxxxx`
- After each action (expanded) or each assertion row (compact), state expected outcome.

#### Scenario shorthand vs setup tables

Use one convention and state it once in **`## FR Coverage`** (e.g. **Legend:** **S1** =
Scenario 1). Keep the **`Scenario(s)`** column in Accounts / Products tables aligned
with that shorthand.
