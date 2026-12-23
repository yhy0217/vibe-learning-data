## Hard Rules

### 1) Account and test data section is mandatory

**Note:** Environment-specific automated seeding from this spec is not available yet;
testers follow the tables below. Future tooling may provision rows from these tables.

The spec must include:

- A list of **brand accounts**
- A list of **retailer accounts**
- Brand/retailer configuration details needed for testing
- Product setup for any brand that needs catalog data
- An **Other entities** table whenever scenarios depend on entities beyond brand /
  retailer / product (e.g. orders, conversations, collections, catalogs)

**Capture static facts in setup tables, not in per-scenario preconditions:** e.g.
region/locale, tax or commission settings, payout configuration, feature flags—put
these in **Required Configuration** for the relevant brand/retailer row so scenarios
can reference **`FX-*`** ids (and, after seeding, runtime tokens copied from
**`/data-seeding`** output) without repeating long configuration prose.

**Do not** pre-generate random **`b_` / `r_` / `p_` tokens** in **`## Accounts and Data Setup`**. Leave the **Brand Token**, **Retailer Token**, and
**Product Token** table cells **empty** (use `—` in Markdown tables) at
**`/spec-testplan`** emission time. After **`/data-seeding`**, testers (or the
seeding agent) **paste** the real tokens from `.env` into those columns **if**
they want a single printable runbook — that backfill is **optional** and is
**not** required for the generator to emit a complete spec.

Runtime token shape (for humans filling cells post-seeding only):

- Brand: `b_` + 10 alphanumeric chars
- Retailer: `r_` + 10 alphanumeric chars
- Product: `p_` + 10 alphanumeric chars

When tokens **are** present (post-seeding), they must be unique in the document
and stable for that test run.

### 2) Product setup must be explicit

If a scenario needs products, include each product in the setup table with:

- **Fixture** (`FX-P*`) and **Brand Fixture** (`FX-B*`) — always
- **Product name** (human-readable, realistic)
- **Product Token** column **empty** until filled from **`/data-seeding`**
- Product-level configuration in **Required Configuration**

### 3) Fixture IDs and `seed-data.yaml`

Every brand / retailer / product / other-entity row in the tables below also carries a
**Fixture** column that holds an `FX-*` id. The `FX-*` id is the join key with the
sibling **`seed-data.yaml`** artifact described in **`references/data-seeding-handoff.md`**.
Use these prefixes (full table in the handoff doc):

- `FX-B<n>` — brand
- `FX-R<n>` — retailer
- `FX-P<n>` — product
- `FX-O<n>` — order
- `FX-COL<n>` — collection (manual)
- `FX-CAT<n>` — catalog (manual)

Rules:

- Every Accounts-and-Data-Setup row has exactly one `FX-*` id.
- Every `FX-*` id used here also appears in `seed-data.yaml` (either under
  `fixtures:` for CLI-seedable entities, or under `manual_setup:` for entities the
  CLI cannot create).
- `FX-*` ids stay stable within the same generated spec — once issued, they do not
  change between regenerations unless the underlying entity is removed.
- **`FX-*` ids are the canonical join key** with **`seed-data.yaml`** and with
  scenario **`Fixtures:`** bullets. Runtime **`b_` / `r_` / `p_` tokens** are **not**
  listed in **`## Accounts and Data Setup`** at generation time; scenarios may
  reference **`FX-*`** and/or tokens **after** testers fill them from seeding
  output (see **`references/scenario-generation.md`**).

## Section 2: Accounts and Data Setup

Open the section with a one-line pointer to the seeding artifact:

> Run `/data-seeding` against `seed-data.yaml` (sibling file) to provision these
> fixtures. **`seed-data.yaml`** carries **`spec_token: ""`** on each fixture until
> seeding completes — backfill those fields from the resulting **`.env`** if you
> want the YAML to mirror runtime tokens. **Token columns in the tables below stay
> empty at generation time**; copy tokens from `.env` into those cells **when** you
> want a fully inlined runbook, then execute scenarios.

Then include all four tables below (omit **Other entities** only when no scenario
needs an entity beyond brand / retailer / product).
Keep each `Scenario(s)` column entry in sync whenever scenarios are added, removed, or renamed.

**Required Configuration** must hold everything a tester needs to choose the right
row (locale, payout/tax settings, flags, etc.). Scenarios should not repeat those facts
in prose.

### Brands

| Fixture | Brand Token | Purpose | Required Configuration | Scenario(s) |
| ------- | ----------- | ------- | ---------------------- | ----------- |

### Retailers

| Fixture | Retailer Token | Purpose | Required Configuration | Scenario(s) |
| ------- | -------------- | ------- | ---------------------- | ----------- |

### Products

| Fixture | Product Token | Product Name (Random) | Brand Fixture | Required Configuration | Scenario(s) |
| ------- | ------------- | --------------------- | ------------- | ---------------------- | ----------- |

### Other entities

Include this table whenever scenarios depend on orders, conversations, collections,
catalogs, or other entities. The **Seeding** column declares whether the data-seeder
CLI can create the row (`fixtures` block in `seed-data.yaml`) or the tester must
stand it up by hand (`manual_setup` block).

| Fixture | Kind | Parent Fixtures | Required Configuration | Seeding | Scenario(s) |
| ------- | ---- | --------------- | ---------------------- | ------- | ----------- |

`Seeding` values:

- **`fixtures`** — kind appears in `entitiesInDataTemplate` from the Faire CLI
  capabilities; the data-seeder will create it automatically. Examples today:
  `order`, `conversation`.
- **`manual_setup`** — kind is in `standaloneOnlyEntities` (or otherwise outside the
  `dataTemplate`); the tester provisions it after seeding. Examples today:
  `collection`, `catalog`, `employee`, `idvRetailer`, `task`.

`Parent Fixtures` lists the `FX-*` ids the entity depends on (e.g. an order's
`FX-B1, FX-R1`).
