---
name: agentic-testing-data-seeding-intake
description: >
  Explicit-only intake for agentic tests that supply a Faire data-seeding request.
  Trigger ONLY when the user explicitly names this skill by command
  (/agentic-testing-data-seeding-intake) or by name ("use the agentic testing
  data-seeding intake skill"). Do NOT trigger for ordinary seeding requests, capability
  questions, or any prompt that does not name this skill.

  When triggered: reuse an existing catalog account from `data/common/` or `data/prerelease/`
  when it already satisfies the full request; otherwise create non-persistent one-time data.
  Fall back to enriching an existing compatible account only when temporary creation is too
  large or impossible. Return credentials to the caller, and file a Warp-delegated Linear
  capability-gap ticket after a successful API workaround.
user-invocable: true
metadata:
  id: 716466a6-0826-4c09-aeb8-da00a4b1a494
  version: 14
  product_area: e2e_infrastructure
---

# Agentic Testing Data-Seeding Intake

## Role

Fulfill a data-seeding request originating from an agentic test while minimizing duplicate
accounts **without mutating shared fixtures unless necessary**.

Selection order is strict:

1. **Reuse** an existing catalog account when it already meets every identity, core, and
   additive requirement. This is always preferred. The catalog spans both `data/common/` and
   `data/prerelease/`; accounts under `data/common/` are seeded into prerelease as well, so they
   are valid candidates and include important long-lived fixtures.
2. **Create** non-persistent one-time data when no catalog account is a full match.
3. **Enrich** an existing core-compatible catalog account with additive child records only when
   step 2 cannot be done quickly or at all.

Temporary creation is **too large or impossible** when any of these is true:

- The request needs several hundred products or orders (or similar large child-data volume).
- The request requires API tokens, secrets, or other credentials that cannot be seeded without
  human intervention.
- Native/CLI create cannot produce the required state at all without those human-held inputs.

A POS-linked retailer (Shopify, Square, Clover, Lightspeed, or any other POS link) always meets
this bar: its link needs a provider access token held in an AWS secret. For a POS request,
only `reuse` is allowed. Look first in `data/prerelease/shipping-receiving/pos-integrations/`
and in folders whose retailer templates set `posLink` or `posLinks`, and confirm the POS type
from the folder README or its secret overlay, not the template's placeholder tokens. When the
caller names a catalog account, check that one first. If no POS account matches, stop and
report the blocker; never create a POS retailer without a working link, and never enrich one.
Other accounts in the same request, such as a brand with products, still follow the normal
selection order. Report each account's own `source` and `catalog_path` in the completion
contract, because the request-wide `selection` cannot show that the POS retailer was reused.

A small additive gap (for example one delivered order, a handful of products) is **not** a reason
to enrich. Create temporary data instead.

This workflow is intentionally non-persistent:

- Never modify or commit files in `Faire/data-seeder`.
- Never open a data-seeder PR.
- Never run `faire data-seeder persist`.
- Never recreate or fundamentally transform a reused account.

Explicit invocation authorizes the Linear capability-gap ticket described below after a
successful API workaround. It does not authorize GitHub writes.

## Required input

Require a natural-language `seeding_request`. A source pull request URL is not an input. Do not
ask for one, infer one from the current branch, or call GitHub APIs / `gh` to look up a PR.
Catalog clone in Step 2 may use `gh repo clone`.

This skill targets `prerelease`. Its catalog is everything seeded into prerelease: both
`data/prerelease/` and `data/common/` (common folders run against prerelease and sandbox).
`data/sandbox/` is out of scope. If the request explicitly names another environment, report
that this intake cannot safely reuse the prerelease catalog and ask the caller to use
`data-seeding` for that environment.

Exception: `new_staging` (also written new-staging, or staging when it means
`https://www.staging.faire.dev`; no other staging host) shares prerelease's databases, so
the same catalog and tokens apply. When the request names `new_staging`, run the same workflow
and pass `environment: new_staging` and `url: https://www.staging.faire.dev` to `data-seeding` in
Step 4 instead of `prerelease`. Report the environment as `new_staging` in Step 7.

## Workflow

### Step 1 — Parse the request

Use `parse-request` to structure entities, quantities, locale, account state, payment terms,
products, orders, and other post-account data. Override persistence to `temporary` regardless of
the original request. If the request asks for persistence or a data-seeder PR, explain that this
intake forbids both and continue temporarily only when that still satisfies the test.

Separate requirements into:

- **Identity requirements:** brand versus retailer and any required linked account types.
- **Core account traits:** country/locale, currency, Insider state, payment terms, verification,
  business/store type, program eligibility, account lifecycle state, and other properties whose
  mutation would change what the account fundamentally represents.
- **Additive requirements:** products, orders, conversations, messages, issue reports, reviews,
  and similar child records that can be added without changing core traits.

When the request does not specify a value, default to: US locale, USD currency, no Insider
membership, no special payment terms, no verification state, and retailer/brand business type
inferred from the entity role. Ask a follow-up only when ambiguity would change the account
type, a core trait, or entity quantity.

Derive `<request-slug>` once: lowercase the first 5 words of `seeding_request`, replace spaces
and special characters with hyphens, then append the last 4 digits of `date +%s` (e.g.
`us-retailer-net60-orders-0482`). Reuse this slug in every
`/tmp/data-seeder/agentic-testing/<request-slug>/` path.

### Step 2 — Locate and inspect the data-seeder catalog

Find an existing `Faire/data-seeder` checkout without changing it. Check these locations:

1. `/workspace/agent-dependencies/data-seeder`
2. `$HOME/agent-dependencies/data-seeder`
3. current repository when it is `data-seeder`
4. `../data-seeder`, `../../data-seeder`, and `$HOME/faire/data-seeder`
5. `/tmp/data-seeder-checkout`

If none of those is a valid checkout (`run_script` or `data/` present), clone only when
`/tmp/data-seeder-checkout` does not exist:

```bash
gh repo clone Faire/data-seeder /tmp/data-seeder-checkout -- --depth 1 --filter=blob:none
```

If `gh` is unavailable, match the setup wrapper: clone `DATA_SEEDER_CLONE_URL` (default
`git@github.com:Faire/data-seeder.git`), then retry `https://github.com/Faire/data-seeder.git`
if SSH fails. If the destination already exists, reuse it — do not clone on top of it. If clone
fails, report the exact error and stop — do not guess that no catalog match exists.

Search tracked content under both `data/common/` and `data/prerelease/`, and search both before
concluding that no candidate matches — several important long-lived accounts live under
`data/common/`. Ignore `data/sandbox/`, untracked files, and generated output. Read
`data/README.md` first when present because it is the catalog index, then inspect the candidate
`data_template*.json`, account templates, and shell scripts. Do not execute candidates during
discovery.

Entity tokens are per-environment, so a token documented in a `data/common/` folder may belong
to sandbox. Use the prerelease token from the candidate's docs or `.env`. If only a sandbox
token is documented, exclude the candidate.

Before selecting an account, apply the compatibility matrix and create-vs-enrich gate in
`references/existing-account-selection.md`, then its reuse and safe-rerun gates. Record the
candidates considered, decisive traits, and selected path as internal
execution evidence. Do not include unrelated account credentials in logs or the caller summary.

Choose one outcome, in this order:

- `reuse`: an account already satisfies all core and additive requirements.
- `create`: reuse is unavailable. This is the default outcome — take it whenever temporary
  creation can actually produce the requested state.
- `enrich`: reuse is unavailable, temporary creation is too large or impossible, and a
  core-compatible account can receive only safe additive records.

A core-trait mismatch never blocks the run. It only rules a candidate out of `reuse` and
`enrich`, which leaves `create`. When the catalog holds nothing compatible, create the data
rather than mutating an incompatible account or reporting a blocker.

Stop and report a blocker only when neither create nor enrich is available: creation is
infeasible (several hundred products or orders, or human-held tokens the seeder cannot mint)
**and** no core-compatible account exists.

### Step 3 — Reuse without recreation

For `reuse`, do not run the candidate's seed folder. Read login email/password from the selected
account template. Resolve entity tokens without recreating data:

1. Use tokens already documented by the candidate.
2. Otherwise use a native read/search operation from faire-cli.
3. Otherwise use a narrowly scoped read-only `faire api call`.

Never rerun a seed folder solely to discover a token. If a token cannot be resolved, continue
with email/password and state clearly that the token was unavailable. In this reuse path, never
rerun the candidate folder under any circumstances.

A requirement that neither the candidate's docs nor a read-only lookup confirms is unknown, and
unknown is not a reuse match: take `create` instead. When reuse is the only allowed path (a POS
account, or a shared account the test signs in with), keep it and report each unconfirmed
requirement. When a token or requirement cannot be read because no native or read-only lookup
exists, that is a capability gap: invoke `data-seeder-capability-check` with the missing read
operation, as Step 6 does, and report its outcome on the `Capability follow-up:` line.

### Step 4 — Create temporary data when needed

For `create`, delegate generation and execution to `data-seeding` with these fixed constraints:

- environment: `prerelease`, or `new_staging` with `url: https://www.staging.faire.dev` when the
  request names it
- persistence: `temporary`
- create_pr: `false`
- workspace: `/tmp/data-seeder/agentic-testing/<request-slug>/`
- no data-seeder checkout writes, branch, commit, push, PR, or persist command

Execute the resulting `faire create data` flow and capture the generated `.env`.

Auth for this create path (and for any later enrich writes): follow
`../data-seeding/references/auth.md`. Do not restate or override that file.

### Step 5 — Add safe records only when create is blocked

For `enrich`, use this path only after Step 2 classified temporary creation as too large or
impossible. Anchor every operation to the selected existing account token. Use native
data-creation-tools / faire-cli operations first. Generate temporary templates only under
`/tmp/data-seeder/agentic-testing/<request-slug>/`; never write them into the
data-seeder checkout.

Examples of normally safe additions:

- Products under an existing brand, preserving the brand's country and shop currency.
- Orders between compatible existing accounts.
- Conversations, messages, reviews, or supported issue reports.

Examples of prohibited transformations:

- Enabling, disabling, or changing Insider membership/bucket.
- Changing country, locale, shop currency, payment terms, verification, business type, account
  role, program eligibility, or lifecycle state to make a candidate match.
- Replacing the owner identity or reusing one account type as another.
- Deleting or rewriting existing products, orders, or account history.

The safe-rerun exception applies only during this enrich path (Step 5), not during reuse
(Step 3). In Step 3, never rerun the candidate folder under any circumstances. In Step 5, if no
native additive operation exists, consult the safe-rerun gate in
`references/existing-account-selection.md`; if all seven conditions pass, a targeted rerun of
only the additive post-steps is permitted. If any condition fails, do not enrich: report that
temporary creation was already infeasible and the enrich fallback cannot proceed, then stop.

### Step 6 — Use API workarounds cautiously

When a required additive operation has no native data-creation-tools / faire-cli path, a
`faire api call` workaround is allowed only if all of these are true:

- The target is prerelease or `new_staging`, never production.
- Source or API discovery identifies the exact endpoint, method, and request schema.
- The operation is additive and does not violate any core-account prohibition.
- A read-before-write check confirms the target account and current state.
- The request body contains only fields needed for the requested test state.
- The operation is not `DELETE`, broad cleanup, or a bulk mutation.
- A read-after-write check can verify the expected result.

Do not treat an API call as permission to invent payload fields or bypass authorization. Retry
only transient failures; stop on authorization or business-rule failures.

An API workaround is `smooth` only when the write returned the expected success response and a
read-after-write check confirmed the requested state. Only then file a capability-gap ticket so
the missing native operation gets built; do not file one when the workaround fails or its result
is uncertain.

File the ticket by invoking `data-seeder-capability-check` with the missing operation, the
workaround endpoint and method, and `workaround_verified=true`. EPDD Foundations / Data Seeder,
`delegate: Warp`. Do not trace a separate endpoint-owning team.

- **Never blocking:** If Linear is unavailable, unauthenticated, or `save_issue` fails, retry once
  for a transient error, then continue and return the caller's credentials. Say plainly in the
  Step 7 summary that the ticket could not be created and why.

### Step 7 — Report credentials to the caller

After successful reuse, creation, or enrichment, return a concise summary in the skill response.

Include:

```text
Agentic test data is ready (reused | created | enriched).

Environment: prerelease | new_staging
Account: <brand/retailer name and type>
Email: <login email>
Password: <login password>
Token: <token, or "not safely resolvable without recreation">
Added: <brief list, or "nothing">
Capability follow-up: <Linear URL | "not filed — <reason>; the request completed anyway" | omit when no API workaround was used and no capability gap was found>
```

When a capability gap was found but the ticket could not be created, the follow-up line is
required, not optional. Report it as an untracked follow-up rather than as a failure of the
intake, and keep returning the credentials above it.

Include each relevant brand/retailer credential block when the request needs multiple logins.
Never include admin secrets, session tokens, API payloads, full `.env` contents, unrelated
candidate credentials, or local filesystem paths.

If execution fails, report the blocked step and smallest actionable cause, but no credentials.

## Completion contract

Return structured evidence to the caller:

```yaml
selection: "reuse | create | enrich"
selected_catalog_path: "data/common/... | data/prerelease/... | null"
core_traits_preserved: true
execution_success: true
accounts:
  - type: "brand | retailer"
    source: "reused | created"
    catalog_path: "data/common/... | data/prerelease/... | null"
    email: "..."
    password: "..."
    token: "..."
additions:
  - "..."
api_workaround:
  used: false
  endpoint: null
  verified: false
linear_follow_up:
  status: "created | not_filed | none_needed"
  url: null
  error: null
```

On failure, set `execution_success: false` and include the final command/operation and blocker.
An unfiled `linear_follow_up` is never such a failure — leave `execution_success: true` and
report the ticket error in `linear_follow_up.error`.

## Handoffs

| Need                                           | Skill / action                                                            |
| ---------------------------------------------- | ------------------------------------------------------------------------- |
| Parse the ordinary request                     | `parse-request`                                                           |
| Generate and execute fresh temporary data      | `data-seeding`                                                            |
| Generate templates for an additive native flow | data-seeder generation sub-skills                                         |
| Native capability confirmation                 | frontend source + `discover-faire-data-capabilities`                      |
| API-gap issue                                  | `data-seeder-capability-check` ticket templates (EPDD Foundations / Warp) |
