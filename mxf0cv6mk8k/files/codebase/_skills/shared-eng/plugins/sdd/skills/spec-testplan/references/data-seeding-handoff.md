# Data-seeding handoff (`seed-data.yaml`)

This file defines the **machine contract** between `spec-testplan` and the
`/data-seeding` workflow. Every successful `/spec-testplan` run emits a
sibling **`seed-data.yaml`** alongside `test-spec.md` so an agent (or human)
can paste it into `/data-seeding` and provision the fixtures the test plan
references.

`test-spec.md` stays the **tester-facing** artifact — readable tables,
**fixture ids (`FX-*`)**, and scenario steps. **Do not** pre-fill
`b_` / `r_` / `p_` runtime tokens in **`## Accounts and Data Setup`**;
testers copy those from the **`/data-seeding`** `.env` (or equivalent)
after provisioning and may paste them into the spec for execution
**outside** that section if helpful. `seed-data.yaml` is the
**agent-facing** artifact — same fixtures, expressed in a shape that
matches the data-seeder
[`parse-request`](../../../../data-seeder/skills/parse-request/SKILL.md)
output (with a few small extensions).

## Output location

Write the file to **`.specs/{id}/seed-data.yaml`** — the same directory as
`test-spec.md`. If the user has asked for a different test-spec path, write
`seed-data.yaml` next to that file (same directory, same basename).

## Top-level schema

```yaml
spec_id: <slug> # short stable id; matches .specs/{id}/ when SDD-managed
environment: prerelease | sandbox | new_staging
use_case: e2e | android | admin | pos | custom
persistence: permanent | temporary
capabilities_source:
  fetched_from: <s3 path> # canonical path used by discover-faire-data-capabilities
  generated_at: <ISO timestamp> # from the capabilities file
  error: <string, optional> # set when S3 fetch failed; degrades the run
# Runtime brand/retailer/product tokens (`spec_token` below) are intentionally
# left empty at spec-testplan generation time. Fill them after `/data-seeding`
# (from `.env` / data-seeder output) or when reconciling the handoff file.
fixtures:
  brands: [...]
  retailers: [...]
  products: [...]
  orders: [...] # only entities present in entitiesInDataTemplate
  conversations: [...] # only when source docs require seeded conversations
manual_setup: # entities NOT in entitiesInDataTemplate
  - kind: collection | catalog | employee | idvRetailer | task | <other>
    fixture_id: FX-...
    note: <markdown string>
scenarios: # cross-link from S# in test-spec.md to fixtures
  S1: [FX-B1, FX-R1, FX-P1]
  S2: [FX-B1, FX-R1, FX-O1]
```

### Required vs optional top-level keys

| Key                   | Required | Notes                                                                                                                                                                                                 |
| --------------------- | -------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `spec_id`             | yes      | Use the SDD spec id when running inside `.specs/{id}/`; otherwise a feature-name slug.                                                                                                                |
| `environment`         | yes      | Defaults to **`prerelease`** unless source docs (or the user) say otherwise — matches data-seeder's default.                                                                                          |
| `use_case`            | yes      | Defaults to **`e2e`**; use `admin` / `android` / `pos` only when the spec specifically targets that surface.                                                                                          |
| `persistence`         | yes      | Defaults to **`permanent`** so `/data-seeding` targets a **data-seeder PR** / durable prerelease seed path. Use **`temporary`** only when the user explicitly asks for throwaway / session-only data. |
| `capabilities_source` | yes      | Always present so the consumer can tell whether the doc was generated against a fresh schema.                                                                                                         |
| `fixtures`            | yes      | At least one entity list. Empty `fixtures: {}` is invalid — if there is genuinely no seed data, do not emit `seed-data.yaml`; document the rationale in `## Internal notes`.                          |
| `manual_setup`        | optional | Required when any scenario depends on an entity that is **not** in `entitiesInDataTemplate`.                                                                                                          |
| `scenarios`           | yes      | Mirrors the **`Scenario(s)`** column in the Accounts tables; one entry per `S#` that uses any seeded fixture.                                                                                         |

## `FX-*` fixture id convention

Stable, document-local labels. Used in `seed-data.yaml` and surfaced in
`test-spec.md` via a new **Fixture** column on the Accounts tables (see
`data-setup.md`).

| Prefix      | Entity              | Example                                                   |
| ----------- | ------------------- | --------------------------------------------------------- |
| `FX-B<n>`   | Brand               | `FX-B1`                                                   |
| `FX-R<n>`   | Retailer            | `FX-R1`                                                   |
| `FX-P<n>`   | Product             | `FX-P1`                                                   |
| `FX-O<n>`   | Order               | `FX-O1`                                                   |
| `FX-C<n>`   | Conversation        | `FX-C1` (use `FX-COL<n>` for collections to disambiguate) |
| `FX-COL<n>` | Collection (manual) | `FX-COL1`                                                 |
| `FX-CAT<n>` | Catalog (manual)    | `FX-CAT1`                                                 |

Rules:

- Unique across the whole `seed-data.yaml`.
- Stable within the same generated spec — once issued, an `FX-*` id does
  not change between runs unless the entity itself is removed.
- Every `FX-*` id appears at least once in the `scenarios:` map; orphans
  fail the quality checklist.
- Every `FX-*` entity row includes a **`spec_token:`** key for downstream
  tooling. At **`/spec-testplan` emission time** the value is **empty**
  (`""`). After **`/data-seeding`** (or manual `faire create data`), the
  executor **backfills** each `spec_token` with the real `b_` / `r_` /
  `p_` token so the YAML stays the system of record. **`test-spec.md` does
  not** list those tokens under **`## Accounts and Data Setup`** — only
  **`FX-*`** ids and configuration facts.

## Per-entity shape

The `details:` map for each entity is **derived from the live S3
capabilities file** — only emit fields that exist in
`templateSchemas.<entity>Template.properties`. Values for enum-typed fields
must come from `enum:` in that schema.

When a user-described attribute (e.g. "Insider", "prepacks", "NAM") cannot
be cleanly mapped to a schema field, do **not** invent one — park the
description under a free-text `notes:` string and add the gap to **`## Internal notes`** in `test-spec.md`.

### Brand

```yaml
brands:
  - fixture_id: FX-B1
    spec_token: "" # filled after /data-seeding — not generated at spec-testplan time
    purpose: US brand with prepacks # one-line, copied from Purpose column
    details: # subset of templateSchemas.brandTemplate.properties
      locale: USA/ENG
      hasPrepacks: true
    notes: | # optional; for unmappable attributes
      "Premium" tier hinted in PRD has no schema field; verify manually.
```

### Retailer

```yaml
retailers:
  - fixture_id: FX-R1
    spec_token: ""
    purpose: NAM retailer with Insider
    details: # subset of templateSchemas.retailerTemplate.properties
      locale: USA/ENG
      insider_status: ACTIVE # value must appear in the schema enum
      payment_term: NET60
```

### Product

```yaml
products:
  - fixture_id: FX-P1
    spec_token: ""
    brand_fixture: FX-B1 # required; ties product to its owning brand
    details: # subset of templateSchemas.productTemplate.properties
      category: ceramics
      prepacks: true
```

`brand_fixture:` must reference an `FX-B*` id defined in the same file.

### Order

```yaml
orders:
  - fixture_id: FX-O1
    brand_fixture: FX-B1
    retailer_fixture: FX-R1
    details: # subset of templateSchemas.dataTemplate.properties.orders
      state: DELIVERED # value must appear in the schema enum
```

Orders may **only** appear under `fixtures.orders` when `orders` is listed
in `entitiesInDataTemplate` from the capabilities file. Otherwise route to
`manual_setup`.

### Conversation

Same rules as Order — only emit under `fixtures.conversations` when
`conversations` is in `entitiesInDataTemplate`.

## `manual_setup` block

Use for any entity not in `entitiesInDataTemplate`
(`standaloneOnlyEntities` from the capabilities file: typically
`catalog`, `collection`, `employee`, `idvRetailer`, `task`).

```yaml
manual_setup:
  - kind: collection
    fixture_id: FX-COL1
    note: |
      Collections live in standaloneOnlyEntities. Create via admin2 after
      the seeded brand/retailer exist. See test-spec.md scenario S5 for
      the expected configuration (which brands, which products).
```

The `note:` must be specific enough that a human can stand up the entity
without re-reading the test spec — call out the parent fixtures and the
relevant `S#` ids.

## `scenarios` map

```yaml
scenarios:
  S1: [FX-B1, FX-R1, FX-P1]
  S2: [FX-B1, FX-R1, FX-O1]
  S3: [FX-B1, FX-R1, FX-COL1] # may include manual_setup ids when the scenario truly needs them
```

Rules:

- Keys mirror the **Legend** in `## FR Coverage` (`S1`, `S2`, …).
- Values are flat lists of `FX-*` ids (from either `fixtures` or
  `manual_setup`).
- Every `S#` that touches a seeded or manual fixture must appear in the
  map. Scenarios that need no seeded data (e.g. logged-out marketing
  pages) are omitted.

## Runtime capabilities fetch

`spec-testplan` fetches the Faire CLI capabilities **once per run** and
reuses the cached file for every fixture under construction. Reuse the
data-seeder helper rather than inventing a parallel S3 path:

1. Call
   [`discover-faire-data-capabilities`](../../../../data-seeder/skills/discover-faire-data-capabilities/SKILL.md)
   (or its setup wrapper). It populates
   `/tmp/faire-cli/faire-cli-capabilities.json` and returns the `commands`,
   `templateSchemas`, `entitiesInDataTemplate`, and
   `standaloneOnlyEntities` fields.
2. Read the cached file when drafting `details:` for each fixture. Validate
   field names and enum values against the matching
   `templateSchemas.<entity>Template`.
3. Set `capabilities_source.fetched_from` and
   `capabilities_source.generated_at` from the discovery output.

### Failure handling (default: stop and ask)

If **`discover-faire-data-capabilities`** fails (missing/expired **SSO**, **VPN**,
`AccessDenied`, network, missing **`faire`** CLI, or any other error loading the
canonical capabilities file):

1. **Stop.** The `/spec-testplan` run is **not** complete — **do not** emit a finalized
   **`seed-data.yaml`** with schema-verified `details:`.
2. **Ask the user** what to do next: typical fixes are **`faire sso`**, corporate
   **VPN**, installing/updating the **Faire CLI**, or retrying when S3 is reachable.
3. You **may** still draft **`test-spec.md`** in the same session **only if** the user
   asks to continue planning without seed data; otherwise wait for a successful
   capabilities fetch before finishing both artifacts.

**User waiver (optional):** If the user **explicitly** says to continue without S3-backed
validation (e.g. _“emit degraded seed-data anyway”_), then emit **`seed-data.yaml`** as a
**stub**:

- Set **`capabilities_source.error`** to a short reason (e.g.
  `"S3 AccessDenied — run faire sso"`).
- Use best-effort field names from reference docs and PRD/FRD/EDD; treat every
  **`details:`** value as **unverified**.
- Add a top-of-file YAML comment:
  `# WARNING: capabilities fetch failed; details fields are unverified.`
- Leave every **`spec_token:`** as **`""`** (same as the default successful path
  at emission time; backfill only after **`/data-seeding`** succeeds).
- Document the degraded run in **`test-spec.md`** under **`## Internal notes` →
  Bounding / traceability** (or **`### Data seeding`**).

Do **not** silently emit a stub without either a **successful** capabilities fetch **or**
an **explicit** user waiver after you have **stopped and asked**.

### Failure handling (quick reference table)

| Situation                           | Action                                                                                 |
| ----------------------------------- | -------------------------------------------------------------------------------------- |
| Fetch succeeds                      | Set **`fetched_from`** + **`generated_at`**; omit **`error`**; validate **`details:`** |
| Fetch fails, user not yet consulted | **Stop and ask** (SSO / VPN / CLI)                                                     |
| Fetch fails, user **waived**        | Emit stub + **`error`** + warning comment + Internal notes                             |

## Worked example

This example is condensed. Real specs will have more fixtures and
scenarios.

```yaml
# Generated by spec-testplan; consumed by /data-seeding
# spec_token fields under fixtures: start empty; fill after /data-seeding from .env.
spec_id: brand-consumables-opt-out
environment: prerelease
use_case: e2e
persistence: permanent
capabilities_source:
  fetched_from: s3://faire-us-east-1-tools2-data-seeder-data/faire-cli/faire-cli-capabilities.json
  generated_at: 2026-05-08T12:34:56Z

fixtures:
  brands:
    - fixture_id: FX-B1
      spec_token: ""
      purpose: Primary toggling brand (opted in by default)
      details:
        locale: USA/ENG
    - fixture_id: FX-B2
      spec_token: ""
      purpose: Second brand for search empty-state
      details:
        locale: USA/ENG
  retailers:
    - fixture_id: FX-R1
      spec_token: ""
      purpose: Business-use buyer (non-exempt)
      details:
        locale: USA/ENG
        is_reseller: false
    - fixture_id: FX-R2
      spec_token: ""
      purpose: Reseller buyer
      details:
        locale: USA/ENG
        is_reseller: true
  products:
    - fixture_id: FX-P1
      spec_token: ""
      brand_fixture: FX-B1
      details:
        category: ceramics
        in_stock: true

manual_setup:
  - kind: collection
    fixture_id: FX-COL1
    note: |
      Product-based collection containing FX-P1. Create via admin2 after
      brands/products are seeded. Required by S22 (PBC restriction path).

scenarios:
  S1: [FX-B1]
  S2: [FX-B1, FX-R1]
  S7: [FX-B2, FX-R1]
  S22: [FX-B1, FX-R1, FX-P1, FX-COL1]
```

## Quality checklist (apply before returning the spec)

- File exists at `.specs/{id}/seed-data.yaml` (or next to a custom
  `test-spec.md` path).
- Top-level keys: `spec_id`, `environment`, `use_case`, `persistence`,
  `capabilities_source`, `fixtures`, `scenarios` are all present;
  `manual_setup` is present when any scenario needs a manual entity.
- `environment`, `use_case`, `persistence` use the enum values from the
  data-seeder
  [`parse-request`](../../../../data-seeder/skills/parse-request/SKILL.md)
  contract (no inventing new strings).
- Every `FX-*` id is unique, follows the prefix table above, and appears
  in at least one `scenarios:` value.
- Every fixture row has **`spec_token:`** present (string; **empty** until
  post-**`/data-seeding`** backfill). Every Accounts row in **`test-spec.md`**
  has a matching **`FX-*`** entry; **token columns in Accounts tables stay
  empty** at generation time (see **`references/data-setup.md`**).
- Every `details:` field maps to a property in
  `templateSchemas.<entity>Template` (or is parked under `notes:` with a
  written justification).
- Entities listed in `standaloneOnlyEntities` are under `manual_setup`,
  never `fixtures`.
- `capabilities_source.fetched_from` and `generated_at` are set on the
  **default** successful path; **`error` is absent**. If **`error`** is
  present, the user **explicitly waived** S3-backed validation after being
  prompted, and `## Internal notes` documents the degraded run.
- `scenarios:` keys match the Legend ids in `## FR Coverage`.
