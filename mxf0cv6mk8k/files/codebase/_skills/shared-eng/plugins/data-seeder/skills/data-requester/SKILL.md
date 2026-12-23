---
name: data-requester
description: >
  Explicit-only bridge between a test scenario and data seeding. Trigger ONLY when the user
  explicitly names this skill by command (/data-requester) or by name ("use the data-requester
  skill"). Do NOT trigger for ordinary seeding requests or for test scenarios that do not name
  this skill.

  When triggered: read the test scenario, investigate the data-seeder, client (web, Android, or
  iOS), and backend repos to infer the minimum test data, states, and settings its steps require
  (for example a logged-in retailer with a payment method to place an order), seed it through
  `agentic-testing-data-seeding-intake` (reusing a catalog account when one fits, always for
  POS), and return the scenario rewritten with login steps
  (email and password only, never a URL) and any inputs the steps need, such as a sign-up email
  or search query, as `Use:` lines. When no data is needed, return the original steps with only
  those `Use:` lines added. When seeding fails, return "ERROR: Failed to seed data" with the
  data-seeder's errors.
user-invocable: true
metadata:
  id: b9bb0730-ab9c-42c5-8710-cf91277b35d2
  version: 6
  product_area: e2e_infrastructure
---

# Data Requester

## Role

Turn a test scenario into a runnable test plan. Work out what data the scenario's steps depend
on, get that data from the data seeder, and rewrite the plan so the setup (where to go, who to
log in as) is part of it.

This skill owns only three things: inferring data requirements, phrasing the seeding request,
and rewriting the plan. It never seeds data itself. All seeding, catalog reuse, retries, auth,
and capability tickets belong to `agentic-testing-data-seeding-intake` and the skills it calls.

Prefer existing accounts. When an account already checked into the data-seeder catalog satisfies
the scenario, the test logs in with that account's credentials instead of seeding a new one.
This is mandatory for POS (point of sale) scenarios: see
`references/existing-account-reuse.md`.

## Input

Require a `test_scenario`: free text describing steps someone wants to test. Steps may be
numbered, bulleted, or prose. Accept an optional `environment` when the request or scenario
names one (for example `Environment: prerelease` or "seed in prerelease"). Do not ask for a PR
URL, ticket, or environment.

## Environment

Seed in the environment the test runs against: `new_staging` or `prerelease`.

- Use `prerelease` when the request names prerelease, such as an Android prerelease build.
- Use `new_staging` when the request names new_staging, new-staging, or staging, or names no
  environment.
- Use `new_staging` for a request that names a sandbox, unless it says the sandbox points at
  prerelease.

New-staging and prerelease share databases, but setting values differ between them. Seed the
settings the data depends on in the same environment the test runs against, or the client can
see a different state than the one seeded. Record the chosen value as `environment` and use it
in Step 5 and Step 8.

On every client (web, Android, and iOS), assume the tester is already on the logged-out homepage
of the environment under test. Never add a URL to the plan; the tester may be running against a
sandboxed environment with a different address.

If the scenario explicitly requires production, do not seed. Return the failure output in Step 6
with the reason `data-requester only seeds staging data; the scenario requires production.`

## Workflow

### Step 1 — Split the scenario into steps

Keep the original steps exactly as written: wording, order, and numbering style. If the scenario
is prose, split it into the actions it describes without rewording them. You will insert setup
steps around these in Step 7; you will not edit them.

### Step 2 — Investigate the repos

Before deciding what data the scenario needs, read the source that defines it, in this order.
`references/repo-investigation.md` explains how to locate each repo and what to search for.
Every repo is read-only, and this step never runs seeding commands or calls a live Faire API.

Local checkouts of all three repos are a prerequisite: `Faire/data-seeder`, the scenario's
client repo, and `Faire/backend`. Locate them before investigating anything. If any is missing,
stop: do not clone it, search GitHub instead, fall back to the inference table, or write a plan.
Output exactly this, then the structured block from Step 8 with `status: failed`:

```text
ERROR: Missing required repositories

<each missing repo, such as Faire/backend, with the paths that were checked>
```

1. **Data-seeder capabilities.** Learn what the seeder can create (entities, fields, enum values
   such as order states and payment terms) and how existing catalog folders seed similar states.
   Use those names and values when you write the seeding request in Step 5. This is for phrasing
   only: do not file capability tickets here, because `data-seeding` Step 0 does that. Never
   conclude here that the seeder cannot create a requirement; Step 5 still sends it to the intake.
   While you are in the catalog, look for an existing account that already satisfies the
   scenario, following `references/existing-account-reuse.md`. Record its catalog folder and
   login email for Step 5; do not run its seed folder.
2. **Client repo.** Pick the client the scenario runs on: `Faire/android` for Android,
   `Faire/ios` for iOS, and `Faire/frontend` for web (the default when the scenario doesn't say).
   Find the screens and sections the steps mention and the API calls they make. This is usually
   the best evidence of what a step needs: which account type the screen requires, what has to
   be in the response for the section to show anything, and what the action call requires (for
   example, checkout needing a payment method).
3. **Backend repo.** Follow those API calls into `Faire/backend` to find the states the data must
   be in (order state, account state, eligibility rules) and any settings that gate the behavior.

Stop when you can answer, for every step: who acts, what must already exist, what state it must
be in, and which settings it depends on. Keep the investigation targeted to the surfaces in the
scenario, and do not audit unrelated code.

### Step 3 — Infer the required data

Walk the steps in order. For each one, decide who is acting and what must already exist for the
step to succeed. Base this on the Step 2 evidence. Use `references/scenario-data-inference.md` as
a starting point for common surfaces, and let the client and backend source win when they
disagree with it.

Include a requirement only when one of these is true:

- A step cannot be completed without it (a retailer account to see a logged-in homepage, a
  payment method to place an order, an existing order to report an issue on).
- It is needed to reach data you are seeding (a login for the account that owns the seeded data).
- The scenario states it explicitly (a Canadian retailer, NET60 terms, an Insider member).

When a later step uses up or adds more of the seeded data (adds an item from a past order to the
cart again, reorders, redeems a credit), state what must still be true after seeding, with the
amount: for example "still orderable after the seeded order, with at least 3 more units in stock".

For each requirement, carry over the state the backend says it must be in and any setting that
must be on for it, so the seeder can put the data in that state rather than only creating it.

Write each requirement as the end state the scenario or the client source needs, with its links,
counts (exact or minimum), and distinctness as stated, and add nothing else. Something that
might lead to that state is not the state: orders alone do not prove CRM membership (see
`references/scenario-data-inference.md`).

Do not fill other gaps. If the scenario skips an action that is not needed to get the seeded
data, leave it alone; the tester handles it. Do not add traits the scenario does not ask for;
the intake applies its own defaults (US, USD, no Insider, no special terms).

Separately, record the **inputs** the steps need: concrete values the tester would otherwise
have to make up, and often gets wrong. Supply a value only when a step requires the tester to
type or choose something and the scenario does not give it:

- **Sign-up or new-account email:** a unique address no existing account uses, in the form
  `data-requester+<slug>-<last 6 digits of date +%s>@faire.test`, where `<slug>` is two or three
  words from the scenario (for example `data-requester+retailer-signup-482913@faire.test`).
  Include a password that meets the sign-up rules from the client source.
- **Search query:** a query that makes the target appear. Prefer the exact name of a seeded
  brand or product. Without seeded data, use what Step 2 showed drives the result (a category,
  keyword, or filter value), and say what the query should surface.
- **Other form values** the step depends on, such as a store name, address, or quantity, taken
  from the client's validation rules so they pass.

Inputs never trigger seeding on their own, and they never add steps the scenario left out.

Record each requirement and input with the step that needs it. You will use those step positions
to place setup instructions and inputs in Step 7.

### Step 4 — Decide whether seeding is needed

Seeding is not needed when every step can run without an account or pre-existing data (logged-out
browsing, public pages, signup flows), or when the scenario already supplies the credentials and
data it needs.

When seeding is not needed, skip Steps 5 and 6 and go to Step 7 with no login setup to insert.
Still add the inputs from Step 3; a sign-up flow needs no seeded data but does need an email to
sign up with.

### Step 5 — Request the data from the intake

Send every requirement from Step 3, including one that Step 2 suggests the seeder cannot
create. Never skip this step or return `failed` because of what Step 2 found: only the intake's
result decides a requirement is missing, and its capability check records the gap.

Write one natural-language `seeding_request` covering every requirement from Step 3. Name each
account role, its required traits, any child data with quantities and states, and any settings
the data depends on. Use the entity names and enum values the data-seeder uses (from Step 2) so
the intake can map the request directly. Mention that the data is for this test scenario so the
intake can judge what "satisfies the request" means. Copy each Step 3 requirement in full. End
the request by asking the intake to list every entity it created or reused, with tokens and
states, because Step 6 checks the requirements against that list. When a requirement is about
state a later seeding write can change (stock, orderability, cart contents, balances), also ask
the intake to read that state back after its last write and report the result in `additions`;
for orderability, the product's availability as the retailer sees it.

Example:

```text
Use agentic-testing-data-seeding-intake. Seed in new_staging. A test needs a US retailer that can log in,
browse the "ideas for you" homepage, and place an order: the retailer needs a valid payment
method and shipping address on file. At least one brand with active, orderable products must be
visible to that retailer. List every entity you created or reused, with its token and state.
```

Invoke the skill explicitly by name and name the chosen `environment`, as the example does with
`new_staging`. The intake only triggers when named, and defaults to prerelease when no
environment is named.

When Step 2 found an existing catalog account that satisfies the scenario, name it in the
request (catalog folder and login email, never its password) and ask the intake to reuse it
rather than create a new account. For a POS scenario, also state that the account must be reused
from the catalog and must not be created, because a new account cannot get a live POS link.
`references/existing-account-reuse.md` has the wording.

Then read `agentic-testing-data-seeding-intake` and follow it fully, including every skill it
hands off to (`data-seeding`, `run-command`, `data-seeder-capability-check`). Those skills have
their own retry loops: `run-command` allows up to three executions with fixes or waits between
them. Do not judge the outcome until the intake has returned its completion contract. A failed
attempt that is still within the retry budget is not a failure.

Do not add retries of your own on top of the intake's, and do not call `data-seeding` directly
to work around an intake failure.

### Step 6 — Check the seeding result

Judge the result by what the test needs, not by whether every seeding step succeeded. Some
failures, such as a post-step for data the scenario never touches, do not affect the test.

Collect every entity the data-seeder reports as created or reused: accounts with their
credentials and tokens, and child records such as products, orders, and conversations. Use the
intake's completion contract (`accounts`, `additions`) and the structured output of the
`data-seeding` run it delegated to (`test_accounts`, created tokens). Check each requirement
from Step 3 against that list:

- **Met:** the list shows the entity, with credentials for accounts, in the required state.
- **Missing:** the list lacks it, shows it in the wrong state, or the seeder logged an error
  about it. A POS requirement is missing unless the POS retailer's own entry in `accounts` has
  `source: reused` from a catalog folder with a POS link; a newly created retailer has no live
  POS link. Judge this per account, not by the request-wide `selection`, which can be `create`
  when other data such as a brand was created.
- **Unverified:** the seeder neither reports it nor logged an error about it, such as a payment
  method that appears only as part of the retailer.

A requirement about state a later seeding write can change (stock, orderability, cart contents,
balances) is met only by a read taken after the last seeding write. Orders, deliveries, returns
and cart writes all change that state, so creation settings such as `PUBLISHED` or `IMMEDIATE`
never prove "still orderable" or "in stock". For orderability, read the product as the retailer
sees it once every order is placed and delivered: it must show no unavailable or out-of-stock
state, and enough stock for every later step that adds it. A requirement you cannot re-read
this way is unverified, not met.

A requirement or token that is unverified because no lookup or read-back exists is a capability
gap, and the intake's `Capability follow-up:` line must name it. When the intake gave no such
line, set `capability_follow_up` to `not filed — the intake reported no capability follow-up for
<what could not be read>`. Never treat that gap as met.

Next, list the run's caveats. Each of these is a caveat, even when every requirement is met:

- a failure the seeder recovered from
- discarded attempts or orphan entities
- a product override made only to steer seeding, such as a minimum order quantity
- a `Capability follow-up:` line saying the capability check was skipped or not run. A missing
  line is not a caveat: the intake omits it when no API workaround was used.
  `not filed` because Linear was unavailable is not a caveat; `not filed` because the check
  never ran is one.

Then choose one outcome:

- **`ready`:** every requirement is met, the seeder logged no errors, and there are no caveats.
- **`ready_with_warnings`:** every account the test logs in as has credentials and no
  requirement is missing, but the seeder logged errors, `execution_success` is false, some
  requirements are unverified, or there is at least one caveat. Produce the plan in Step 7,
  preceded by this note:

  ```text
  WARNING: Data seeding reported problems that may affect this test

  <each unverified requirement, then each caveat, then the data-seeder's errors, verbatim>
  ```

- **`failed`:** any account the test logs in as has no credentials, or any requirement is
  missing. Do not produce a plan. Output exactly this, then the structured block from Step 8:

  ```text
  ERROR: Failed to seed data

  <each missing requirement, then the data-seeder's errors, verbatim>
  ```

For the errors in either note, copy what the data-seeder logged: the blocked step and cause the
intake reported, the final command and its exit code, each entry in `errors` (type and message),
and the relevant lines of the final execution logs. Do not paraphrase, summarize away, or guess
at errors that were not logged. Omit credentials, session tokens, and `.env` contents. A capability
follow-up that could not be filed is not a seeding error; report it only in
`capability_follow_up`.

### Step 7 — Rewrite the plan

Insert setup instructions and inputs into the original steps. Change nothing else.

- **First account:** before the first step that needs a logged-in account, add
  `From the logged-out homepage, log in as <email> with password <password>.` This is usually the
  first step, but place it wherever the first account-dependent step is. Do not add a URL, an
  install step, or an environment-switching step.
- **Switching accounts:** when a later step is performed by a different account (for example the
  brand accepts the order the retailer placed), add
  `Log out, then log in as <email> with password <password>.` immediately before that step.
- **Seeded data the tester must find:** when a step refers to data you seeded and the tester
  needs an identifier to find it (an order, a specific brand), name it in a setup step, such as
  `Open order <token> from the Orders page.` Only add this when the tester could not otherwise
  locate the data.
- **Inputs:** keep the original step's wording and add an indented `Use:` line beneath it with
  the values from Step 3, such as `Use: email data-requester+retailer-signup-482913@faire.test,
password Example-Password-1.` or `Use: search query "Lavender Candle" (the seeded product).`
- **No data seeded:** return the original steps, with only the `Use:` lines added. When there are
  no inputs either, return them unchanged.

Numbering: if the original steps were numbered, renumber the full list after inserting setup
steps. If they were bulleted, keep bullets. If the scenario was prose, return numbered steps.

Example input:

```text
On the "ideas for you" homepage, click on a product in this section and place an order for it.
```

Example rewritten plan:

```text
1. From the logged-out homepage, log in as qa-retailer-0482@faire.test with password
   Example-Password-1.
2. On the "ideas for you" homepage, click on a product in this section and place an order for it.
```

Example with no seeding, only inputs:

```text
1. Sign up as a new retailer.
   Use: email data-requester+retailer-signup-482913@faire.test, password Example-Password-1.
2. Search for a candle brand and open its page.
   Use: search query "candles".
```

### Step 8 — Return the result

Return the rewritten plan (with the `WARNING:` note first when there is one) or the `ERROR:`
output, then this structured block so an agentic test runner can parse the outcome:

```yaml
status: "ready | ready_with_warnings | no_data_needed | failed"
environment: "new_staging | prerelease"
client: "web | android | ios"
sources_checked:
  - "<repo and file or symbol that decided a requirement, such as Faire/backend OrderService.placeOrder>"
seeding_request: "<the request sent to the intake, or null when no data was needed>"
selection: "reuse | create | enrich | null"
accounts:
  - role: "retailer | brand"
    source: "reused | created"
    email: "..."
    password: "..."
    token: "..."
seeded_data:
  - "<each entity the data-seeder reported, with its token and state>"
requirements:
  - need: "<requirement from Step 3, in full>"
    result: "met | unverified | missing"
inputs:
  - step: "<the original step the input belongs to>"
    value: "<the value supplied, such as a sign-up email or search query>"
errors:
  - "<each missing repo or data-seeder error, verbatim; empty when status is ready or no_data_needed>"
capability_follow_up: "<the intake's capability follow-up line, the Step 6 not-filed line, or null>"
```

On failure, set `status: failed`, leave `accounts` empty, and copy the errors into `errors`. With
warnings, keep the accounts and copy the errors into `errors`.
Never write `status: ready` while `capability_follow_up` says the check was skipped or not run;
that is a Step 6 caveat, so the status is `ready_with_warnings` and the WARNING note says the
capability check did not run.
Include only credentials the intake returned for this scenario. Never include admin secrets,
session tokens, full `.env` contents, or local filesystem paths, except the checked paths for a
missing repo.

## Handoffs

| Need                                         | Skill                                   |
| -------------------------------------------- | --------------------------------------- |
| Locate and search the repos                  | `references/repo-investigation.md`      |
| Map scenario steps to required data          | `references/scenario-data-inference.md` |
| Find an existing account, including POS      | `references/existing-account-reuse.md`  |
| Reuse or create the data, return credentials | `agentic-testing-data-seeding-intake`   |
