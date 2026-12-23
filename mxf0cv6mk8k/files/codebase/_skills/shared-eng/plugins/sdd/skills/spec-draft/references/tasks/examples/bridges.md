# Examples: Bridge & Infra Task Templates

Load this file when inserting bridge tasks (WEB_API, BF, RPC_CONFIG) or a standalone BE_SETTING group.

---

## WEB_API bridge task

Insert between the BE task that creates the API surface and the FE task that consumes it.

```markdown
### Group: WEB_API — Web API Codegen Sync

**Implements:** {same FR-IDs as the BE task triggering codegen}

#### Task sdd.p1.web_api.1: Run web-api codegen for {feature} endpoint

| Field           | Value                                      |
| --------------- | ------------------------------------------ |
| Priority        | P0                                         |
| Repo            | `git@github.com:Faire/frontend.git`        |
| Deployment unit | shared-lib                                 |
| Depends on      | {BE task that creates the Api.kt / .proto} |
| Implements FRD  | {FR-XXX}                                   |
| Implements EDD  | API Spec                                   |

**Code pointers:**

- `CALL` — `generateWebApiAll script` — triggers BE → S3 code-gen pipeline
- `CALL` — `yarn nx g web-api` — pulls generated types + hooks into frontend repo
- `PATTERN` — `@faire/web-api--source/endpoints/` — verify generated hook exists before FE task starts

**Description:**

Run the web-api code-gen pipeline after the {feature} endpoint is deployed to backend.
Ensures `@faire/web-api--source` contains the generated TS hook before FE work begins.

Acceptance criteria:

- AC1: GIVEN the BE endpoint is deployed WHEN generateWebApiAll runs THEN the generated hook appears in `@faire/web-api--source/endpoints/{endpoint}/`
- AC2: GIVEN the generated hook exists WHEN `yarn nx g web-api` runs THEN the TS types are importable without errors

Definition of done:

- Generated hook file exists and compiles
- No TypeScript errors in hook import

Scope boundaries:

- Does NOT implement UI (FE tasks handle that)
- Does NOT modify backend ({BE task ID} handles that)
```

---

## BF bridge task

Insert when Task A creates a new table/column and Task B reads that data, and the EDD mentions backfill or data population.

```markdown
### Group: BF — Backfill

**Implements:** {FR-IDs that depend on populated data}

#### Task sdd.p1.bf.1: Backfill {entity} into {table_name}

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P1                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Deployment unit | {same unit as the DB task}         |
| Depends on      | {DB task that creates the table}   |
| Condition       | backfill-complete: {DB task ID}    |
| Implements FRD  | {FR-XXX}                           |
| Implements EDD  | Data Model                         |

**Code pointers:**

- `CREATE` — `{service}/src/main/kotlin/com/faire/{domain}/backfill/{Feature}Backfill.kt` — `Backfill<Entity, Pkey, Param>` subclass
- `MODIFY` — `{service}/src/main/kotlin/com/faire/{domain}/{ServiceModule}.kt` — register with `BackfillModule.create<{Feature}Backfill>()`
- `PATTERN` — `{service}/src/main/kotlin/com/faire/{domain}/backfill/` — follow existing backfill for `@TagProductArea` + `@NotifyAfter` annotations
- `TEST` — `{service}/src/test/kotlin/com/faire/{domain}/backfill/{Feature}BackfillTest.kt`

**Description:**

Register a Backfila backfill job to populate `{table_name}` with existing {entity} data.
Downstream reads must not proceed until this backfill completes.

Acceptance criteria:

- AC1: GIVEN the table exists and the backfill is triggered WHEN the job runs THEN all existing {entity} rows are written to `{table_name}`
- AC2: GIVEN a partially-completed backfill run WHEN the job resumes THEN no rows are duplicated

Definition of done:

- Backfill registers in `BackfillModule` and is visible in Backfila UI
- Test verifies idempotency

Scope boundaries:

- Does NOT modify the table schema ({DB task ID} handles that)
- Does NOT flip any migration flag (human decision after backfill completes)
```

---

## RPC_CONFIG bridge task

Insert when Task B makes a new cross-service RPC call. Choose variant based on `cross_service_eligibility`.

**Variant A — full wiring (no ServiceClientModule exists):**

```markdown
### Group: RPC_CONFIG — RPC Client Configuration

**Implements:** {FR-IDs that require the cross-service call}

#### Task sdd.p1.rpc_config.1: Wire {caller} → {callee} RPC client

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P0                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Deployment unit | {caller service}                   |
| Depends on      | _(none)_                           |
| Implements FRD  | {FR-XXX}                           |
| Implements EDD  | {Section}                          |

**Code pointers:**

- `CREATE` — `{caller}/src/main/kotlin/com/faire/{caller}/{Callee}ServiceClientModule.kt` — DI wiring for RPC client
- `MODIFY` — `{caller}/src/main/kotlin/com/faire/{caller}/{CallerApp}Module.kt` — install `{Callee}ServiceClientModule`
- `MODIFY` — `platform-configs/infra/terraform/platform/backend/configs/production/configvars.yaml` — add `{CALLEE}_BASE_URL`
- `PATTERN` — `{caller}/src/main/kotlin/com/faire/{caller}/` — follow existing `*ServiceClientModule.kt` for structure
- `TEST` — `{caller}/src/test/kotlin/com/faire/{caller}/{Callee}ServiceClientModuleTest.kt`

**Description:**

Create the `{Callee}ServiceClientModule` to wire the {callee} RPC client into the {caller} service via DI,
add the `{CALLEE}_BASE_URL` configvar, and verify Linkerd mTLS connectivity (automatic — no allow-list needed).

Acceptance criteria:

- AC1: GIVEN the module is installed WHEN the {caller} service starts THEN `{Callee}Service` is injectable without errors
- AC2: GIVEN a test environment WHEN the RPC client is used THEN it resolves to the correct base URL

Definition of done:

- Module installs cleanly in AppModule
- `{CALLEE}_BASE_URL` present in configvars.yaml
- Test validates DI wiring

Scope boundaries:

- Does NOT implement the business logic using the RPC call ({task that uses it} handles that)
- Does NOT configure K8s service (managed by platform-configs separately)
```

**Variant B — partial wiring (ServiceClientModule exists, configvar missing):**

Same structure but omit `CREATE` of the client module; only `MODIFY` configvars.yaml.

---

## BE_SETTING group (standalone)

Use only when the spec has no BE group to attach the setting to (pure FE or infra-only spec).

```markdown
### Group: BE_SETTING — Feature Setting

**Implements:** {FR-IDs}

#### Task sdd.p1.be_setting.1: Add {SettingName} feature setting

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P0                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Deployment unit | {service that owns the setting}    |
| Depends on      | _(none)_                           |
| Implements FRD  | {FR-XXX}                           |
| Implements EDD  | Settings                           |

**Code pointers:**

- `CREATE` — `{service}/src/main/kotlin/com/faire/{domain}/settings/{SettingName}.kt`
- `PATTERN` — `{service}/src/main/kotlin/com/faire/{domain}/settings/` — follow nearest existing setting

**Description:**

Add the `{SettingName}` feature setting (type: `{type}`, scope: `{scope}`).

Acceptance criteria:

- AC1: GIVEN the setting is false WHEN {the gated entry point is called} THEN {disabled behaviour}
- AC2: GIVEN the setting is true WHEN {the gated entry point is called} THEN {enabled behaviour}

Definition of done:

- Setting registered and visible in settings admin
- Default value is false

Scope boundaries:

- Does NOT implement business logic ({task that uses the setting} handles that)
```
