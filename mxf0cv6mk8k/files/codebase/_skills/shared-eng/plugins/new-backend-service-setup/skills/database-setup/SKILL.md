---
name: database-setup
description: >-
  Set up a new backend service's database, branching on the mutually
  exclusive options: a fresh MySQL (provision own RDS + bootstrap the
  schema_version table), sharing an existing MySQL — the monolith's
  (backend_external_rds_access with read/write table grants), CockroachDB, or
  DynamoDB. Part of New Service Setup.
  Use whenever a service needs data storage wired up — phrases like "set up the
  database for <service>", "give <service> access to the monolith DB", "provision
  MySQL for <service>", "configure RDS access", "share the monolith database".
  This is separate from `provision-infra` because the DB choice is a
  branch not every service takes the same way, and sharing-monolith has strict
  ordering and multiple Spacelift confirms.
metadata:
  product_area: INFRA
  id: 1aa182a2-8bf1-4e50-8df0-4ddf4e83425d
  version: 1
---

# Database Setup

Wire up the service's database. There are four mutually exclusive modes — pick
based on the design doc; most services extracting from the monolith use **Mode
B**. **Many new services need no database at all — if so, skip this skill
entirely** (the driver treats DB as opt-in).

## Tools / integrations needed

GitHub (platform-configs PRs), Spacelift (production/`backend` stack confirms),
a MySQL client for Mode A's `schema_version` bootstrap (access to an existing
service's DB and the new DB), and — for Mode C (CockroachDB) — the CRDB module
tooling in platform-configs plus guidance from **#pod-platform-performance-and-insights**.

This skill's Terraform work is entirely in `platform-configs`. If no checkout is
reachable, **stop and tell the user** — don't clone it. A missing repo means the
environment isn't set up for this work, and a bare clone has no
Spacelift/terraform context, so it fails later and further from the cause. Ask
them to point at the existing path. (Reading one file to answer a state check
doesn't need a checkout — use GitHub file fetch.) If the driver passed you a
path, use that.

## Input

- `service_name` — confirmed service name.
- **Mode** — `fresh-mysql`, `share-existing` (share an existing MySQL, i.e. the
  monolith's), `crdb` (CockroachDB), or `dynamodb` (DynamoDB). Ask which if not
  supplied; normally exactly one — **except** the one verified combination
  below.
- For `share-existing`: the list of tables the service reads and read/writes.

**One supported combination: `share-existing` + `crdb` together**, for a
service migrating off the monolith's MySQL onto its own CockroachDB (MySQL→CRDB
cutover). This is real and in production — `brands` and `shipping` both run
`backend-database-access.tf` (Mode B) and `cockroachdb.tf` (Mode C) side by
side, wired at the code level via `FaireMiskDualDbModule` (installs both
`FaireMiskMySqlPersistenceModule` and `CockroachDbPersistenceModule`, then
routes each `Transactor` call via `TransactorRouter`/`DatabaseSelector`, with
optional shadow-reads against CRDB and `EntityReplicationModule` for the
DMS→GER replication pipeline). If the design doc describes an extraction that's
migrating existing monolith data onto CockroachDB (not just a brand-new,
CRDB-only service), do **both** Mode B and Mode C rather than forcing a single
mode — reference `infra/terraform/brand/brands/` or
`infra/terraform/value/shipping/` for the combined Terraform shape, and
`FaireMiskDualDbModule`'s doc comment for the app-side wiring. This is the only
verified combination — don't generalize to other mode pairs (e.g.
`fresh-mysql` + `dynamodb`) without a similar concrete precedent.

## Prerequisite

The service's `platform-configs` deployment directory
(`infra/terraform/<pillar>/<service_name>/`) must already exist — the RDS access
module and DB users key off the deployment identity it defines (`<service>_web` /
`<service>_worker`), so there's nothing to attach to without it. If it's absent,
stop and tell the user to run `provision-infra` first.

## State check first (idempotency)

Probe before acting; converge, don't duplicate. What to check depends on mode
(below). Also search for an existing open PR for the service's DB change and
continue it.

---

## Mode A — fresh MySQL (own RDS)

Use when the service owns a brand-new database.

**State check:** own-RDS resource declared in the service's platform-configs
dir + applied; `schema_version` table exists in the new DB with `installed_rank`
as `AUTO_INCREMENT`.

**Steps:**

1. **Provision RDS** — add the service's own RDS to its platform-configs dir
   (example `Faire/platform-configs#6088`). This is infra → same Spacelift
   confirm rules as `provision-infra` (production workspaces pause for a
   manual confirm).
2. **Bootstrap `schema_version`** — once the DB exists, create the
   `schema_version` table so migrations have a starting point. Get the DDL by
   running `show create table schema_version` against **any** existing service's
   DB you can already reach (the table is the same everywhere — it's Flyway's; the
   monolith or a nearby service both work), then apply it verbatim to the new DB.
   **Ensure `installed_rank` is `AUTO_INCREMENT`** — a common, breaking miss.
   This is a SQL operation against the DB, not a Terraform apply — so if you have
   no MySQL client or credentials in this session, don't stall: ask the user to run
   the `show create table` and paste the DDL, or to apply it themselves.

---

## Mode B — share an existing MySQL (the monolith)

Use when the service reads/writes the monolith's existing database. Follow **in
this order** — RDS Proxy credential propagation depends on it.

**State check:** `STRING_ENCRYPTION_KEY` wired; `backend_external_rds_access`
module present with correct `read_tables` / `read_write_tables`; `<service>_web`
/ `<service>_worker` in `server_audit_excl_users`; each `backend` stack has been
re-run so the proxy picked up the new credentials.

**Steps (in order):**

1. Configure the service to use the monolith's `STRING_ENCRYPTION_KEY`
   SecretConfigVar.
2. Set up `backend_external_rds_access` for the service; set `read_tables` /
   `read_write_tables` to exactly the tables it uses. Include **read/write on
   `task_runs`** if task persistence/monitoring is enabled. Example config:
   `platform-configs/infra/terraform/value/orders/backend_database_access.tf`.
3. In the `platform-configs` repo, add `<service>_web` / `<service>_worker` to the
   `server_audit_excl_users` list in `backend_app_infra/rds.tf` (see example PR
   #43223 for the exact list format).
4. **Trigger a run on each `backend` stack (one per env) in Spacelift** so RDS
   Proxy picks up the auth credentials. Enumerate the set from Spacelift itself —
   the `backend` project's stacks, one per environment; don't assume a fixed count,
   it changes. Use whatever Spacelift access this session has (MCP tools if
   connected, otherwise the UI). **If you have no Spacelift access, don't guess the
   list**: ask the user to enumerate the `backend` stacks, then tell them which to
   trigger. Every one must be triggered and confirmed applied — a missed stack
   means that environment can't authenticate.
5. **Cap the connection pool in production.** In the service's
   `configs/production/configvars.yaml`, set `HIBERNATE_MAXIMUM_POOL_SIZE: 4`
   (default is 16). The monolith's RDS Proxy has finite connection capacity shared
   across every service borrowing it — leaving the default risks exhausting it.

Example PR: `Faire/platform-configs#43223`.

**Check the in-repo skill first.** Before opening the PR, look for
`.agents/skills/backend-database-access/SKILL.md` in the `platform-configs`
checkout. If it's there, read it and take **two things** from it as authoritative
over anything written here, since they drift: the current
`backend_external_rds_access` **module version**, and the exact
`server_audit_excl_users` **list format**. Everything else follows the sequence
above. If that skill isn't present, just proceed with these steps.

**Application-side gotchas** (from the "Multi-Database Learnings" runbook — the
Kotlin work beyond the Terraform):

- Define Hibernate entity classes for the borrowed tables in a **dedicated
  persistence module** matching the monolith's schema exactly; don't mix them
  with CockroachDB-backed entities in the same module.
- Model monolith tables the service only reads (e.g. join targets it doesn't own)
  as **read-only view entities**, not full read/write entities.
- **Single-region only.** The monolith's MySQL is us-east-1; never let a
  non-US region talk to it directly (latency).
- Add the **sandbox/dev DB-name env var** so ephemeral sandboxes/e2e can resolve
  the monolith's dev MySQL, and confirm whether the service's itest target needs
  the baked monolith MySQL snapshot.

---

## Mode C — CockroachDB (CRDB)

Use when the design calls for CockroachDB instead of MySQL. This is rarer and
heavier than the MySQL modes — **ask questions in
\#pod-platform-performance-and-insights** as you go. Full detail and sample PRs
live in the [cockroachdb module README](https://github.com/Faire/platform-configs/blob/main/infra/terraform/modules/cockroachdb/README.md);
read it (and each sample PR's **Rollout** section) before applying.

Three modules, provisioned in order — `cockroachdb_parameters` → `cockroachdb` →
`cockroachdb_users` — split across **two separate PRs** (the dependencies can't
resolve in a single Terraform plan).

**State check:** cluster provisioned (`cockroachdb_parameters` applied on the
`production` workspace); database + users provisioned (`cockroachdb` /
`cockroachdb_users` applied); CRDB connection wired into the app module
(`crdb_configvars` / `crdb_secrets`).

**PR 1 — provision the cluster** (`cockroachdb_parameters`):

1. Copy the `*.tf` boilerplate from a sample PR (single-region #34781,
   multi-region #27555); the real work is the `*.yaml` config.
2. Non-prod uses shared clusters (no new cluster in the plan); a real cluster is
   created only on the `production` workspace (us-east-1). Set capacity/regions in
   `env.production.yaml` (`cockroach_storage_gib`, `cockroach_num_virtual_cpus`,
   `cockroach_regions`).
3. **Update the terraform lockfile** (you're adding providers) or the plan fails.
4. Provisioning a cluster takes ~20–30 min. Multi-region: apply prod first via the
   `deploy` label to get the cluster UUID for secondary regions
   (`cockroach_region_disabled` to skip nodes).

**PR 2 — database, users, and wiring** (`cockroachdb` + `cockroachdb_users`):

1. Copy from a sample PR (#35100 brands — recommended, includes config wiring;
   #27577 infra-checker — multi-region). Creates the DB, backups, Datadog metric
   export, k8s connectivity, and users/grants.
2. Use an intent-based SQL provider alias like `crdb-sql` to avoid clashing with a
   MySQL provider.
3. Wire connection details into the app module (`faire_misk_app` / `faire_node_app`)
   via `crdb_configvars` + `crdb_secrets` (passed as `extra_config_vars` /
   `generated_unencrypted_secret_config_vars`) — see the brands PR #35100.
4. **Update the lockfile again.**

## Mode D — DynamoDB

Use when the design calls for a DynamoDB table rather than a relational store
(key-value / high-write, no cross-table joins). Like Mode C this is provisioned
in the service's own platform-configs dir via a shared module, and its
connection details are wired into the app module.

Because the module version, options, and IAM wiring change over time, **don't
hard-code specifics from memory**: locate the current DynamoDB module under
`platform-configs/infra/terraform/modules/` (search for `dynamodb`) and copy the
shape from a recent sibling service that already uses it, and **ask
\#pod-platform-performance-and-insights** to confirm capacity mode
(on-demand vs provisioned), table/key schema, and any backup/PITR requirements
before applying.

**State check:** the DynamoDB table module is declared in the service's
platform-configs dir and applied on each target workspace; the table's
name/ARN and the app's IAM access are wired into the app module
(`extra_config_vars` / the module's IAM outputs); the service can actually
read/write the table.

**Steps:**

1. Add the DynamoDB table module to the service's platform-configs dir, modeled
   on a current sibling, with the table/key schema from the design doc.
2. Wire the table name + IAM access into the app module so the running service
   can reach it.
3. Apply via Spacelift — **production workspaces pause for a manual confirm**,
   same as Mode A.

## Human action / pause points

- **PR review + merge** — this skill opens the `platform-configs` PR but doesn't
  merge it. Surface the link and tell the user it needs review + merge; nothing
  below happens until it lands.
- **Mode A:** the RDS terraform hits production stacks → **manual Spacelift
  confirm per production workspace** after merge.
- **Mode B, step 4:** you must **manually trigger/confirm a run on each `backend`
  stack, one per environment** — this is several confirms, not one. Pause and
  instruct the user, then verify each ran before reporting done.
- **Mode C:** two PRs, each with production-workspace Spacelift confirms; a
  ~20–30 min cluster provisioning wait after PR 1; and, for multi-region /
  staging2 (prerelease infra), the `deploy` label + manual apply ordering per the
  sample PR's Rollout section. Pause at each and follow the README.
- **Mode D:** the DynamoDB terraform hits production stacks → **manual Spacelift
  confirm per production workspace** after merge.

## Completion — what to report

- Mode A → own RDS provisioned + `schema_version` bootstrapped.
- Mode B → shared access to the existing (monolith) MySQL wired up.
- Mode C → CockroachDB cluster + database/users provisioned and wired in.
- Mode D → DynamoDB table provisioned and wired into the app.

Report `done` only after the relevant Spacelift runs have applied (Mode A / Mode
C / Mode D) or all `backend` stacks have been re-run (Mode B). Otherwise
`awaiting-spacelift-confirm`.

## Verify (postcondition)

Re-run the mode's state check. For Mode B, confirm the RDS Proxy credentials are
live (the service can authenticate). For Mode C, confirm both PRs applied, the
cluster/database/users exist, and the app module reads the CRDB config vars — not
merely that the PRs merged.
