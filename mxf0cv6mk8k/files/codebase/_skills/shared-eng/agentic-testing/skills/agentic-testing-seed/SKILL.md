---
name: agentic-testing-seed
description: Seeds data in the requested environment for one scenario of the agentic testing pipeline, on any platform, through the data-requester skill, and uploads the scenario with its steps rewritten for that scenario's Execute. Platform-agnostic. Use when the agentic testing pipeline runs its Seed stage.
metadata:
  id: 87a58bdb-6beb-48c8-97e8-ee96c1c895a8
  version: 11
  product_area: AI_TOOLS
user-invocable: false
---

# Agentic Testing Seed

Read the Gate and Return sections before you seed. They define this stage's
gate and return contract.

Seed is the same on every platform: `resolve_seed.py` gives it one scenario, it
hands that scenario to the data-requester skill, and it never runs the client. Shared paths
(`agentic-testing/...`, `plugins/...`) start from
`<workspace_root>/shared-eng`; work from there. Read
`agentic-testing/references/handoff.md` for prefixes and uploads. It runs on
Linux.

## Gate

Use the data-requester skill at
`<workspace_root>/shared-eng/plugins/data-seeder/skills/data-requester/SKILL.md`
for every scenario, with the supplied `environment` and the scenario's
prerequisites, steps, and expected outcome. The skill owns repo investigation,
seeding, recovery from recoverable failures, and the rewritten steps. Do not
bypass it with `faire create data`, `agentic-testing-data-seeding-intake`, or a
data-seeding sub-skill.

Never decide yourself that a scenario's data is unsupported, cannot be seeded,
or lacks a capability, even when the source you read suggests it. Run the skill
to its structured block; only its result, with its `capability_follow_up`,
decides and records that.

The skill needs local checkouts of `Faire/data-seeder`, the client repository,
and `Faire/backend` under `<workspace_root>`. When it reports
`ERROR: Missing required repositories`, upload a `blocked` file with that
error; never clone a repository to work around it.

If the supplied `environment` is not `prerelease` or `new_staging`, upload a
`blocked` seeded-scenario file and return `status: "blocked"` without seeding.

If the skill returns `status: failed`, an `ERROR:` line, no structured block, an
`environment` other than the supplied one, or any `missing` requirement, the
terminal result is `blocked`. The blocked file's reason must include the
skill's `ERROR:` line and its first `errors` entry. Read-only verification
after a successful skill run is allowed.

When `resolve_seed.py`'s `status` is `blocked`, do not seed. Upload a `blocked`
seeded-scenario file to `seeded_uri` and return `status: "blocked"`. When
`seeded_uri` is `null`, upload nothing and return `status: "blocked"` with the
`message` as `blocked_reason`. The blocked file takes its `message` as `reason`,
its `blocked_by` as `seeded_data_status.blocked_by`, and its `reason` as
`blocked_cause`, and since `seed_input.json`'s `scenario` is then `null`, its
`scenario` is just `{"id": "<scenario_id>"}`.

When `seed_input.json`'s `scenario` has empty `steps`, upload a `blocked`
seeded-scenario file without seeding, unless it has an `entry_route`: a link
scenario that only checks where the link lands has no steps, and still needs its
account and sign-in from `entry_state`.

## Seed

Your request includes `run_id`, `run_context_uri`, `scenario_id`, `client`,
`environment`, and `checkout`. A rerun also includes `critique_verdict_uri`, the
S3 URI of a Critique verdict; without it, behavior is unchanged.

Resolve the scenario first, adding the bracketed flag only when you were given
that input; never read the verdict yourself:

```bash
export RUN_ID="<supplied run_id>"
SEED_INPUT="$(python3 "<workspace_root>/shared-eng/agentic-testing/scripts/resolve_seed.py" \
  --run-context-uri "<supplied run_context_uri>" --scenario-id "<scenario_id>" \
  [--critique-verdict-uri "<critique_verdict_uri>"])"
```

`$SEED_INPUT` is the path of `seed_input.json`, which holds `scenario`, the active scenario every later step copies;
`app`, the scenario's app; `hint`, the verdict's `rationale`, or `null` without
one or for a `transient_seed_error` verdict;
`critique_verdict_uri`, the reseed signal: the supplied verdict URI, or `null`
without one; `critique_mode`, the verdict's `mode`, or `null`; and `seeded_uri`,
where every seeded-scenario file goes. When `critique_verdict_uri` is set, its
name is `<scenario_id>_seeded_scenario_critique_reseed_<mode>.json`, named by
`critique_mode`, so neither the write-once original nor another reseed file is
ever overwritten. Seed reads nothing from `run.json` or `test_plan.json`
itself.

Then follow handoff.md's Checkout in `checkout`, and return to shared-eng. If it
prints `checkout blocked`, upload a `blocked` seeded-scenario file with that
text as `reason`.

1. Seed only the active scenario. Never share a working directory or a seed
   with another scenario.

2. Write the scenario as data-requester's `test_scenario`, copying every
   field word for word:

   ```text
   Environment: <environment>.

   Client: <client>, the <app> app. The tester applies these client
   setting overrides in the client; do not seed them: <setting_overrides as
   JSON, or "none">.

   Prerequisites:
   - <each `data` entry>
   - <only when `entry_state` says the tester is signed in with a shared account:
     "The tester signs in with the shared <role> account; do not seed or sign in that
     account.">

   Steps:
   1. Get to this starting point: <entry_state>
   2. <each step's `step` text, in order>

   Expected outcome:
   - <each step's `expected_result`>
   ```

   When `hint` is not `null`, add a concise summary of it after the steps as a `Context (not data to seed):` line, never under
   `Prerequisites:`; still copy `setting_overrides` and each step's `step`
   and `expected_result` word for word from the active scenario.

   data-requester adds a sign-in only before the first step that needs an
   account, so a scenario that runs logged out comes back with no sign-in step
   and stays logged out.

3. Invoke the skill by name ("Use the data-requester skill") with that
   `test_scenario`. Read its `SKILL.md` directly, and every skill it hands off
   to from the same `skills/` folder; `read_skill` cannot load them. Run their
   scripts from that skill's folder. Follow them fully, including any tickets they file; in a
   benchmark run, the supplied `benchmark_case_v3` limits also apply. Do not
   add retries on top of the skill's, never replace it with SQL or admin
   mutations, backdated timestamps, or guessed fields, and never edit its
   rewritten steps.

4. Upload the seeding recipe into the folder that holds `seed_input.json`'s
   `seeded_uri`: the `data_template.json` the seeding ran and each entity
   template file it names. Copy them into `seed_recipe/`, keeping each
   template's path relative to `data_template.json`. Never copy the `.env`.
   When the seeding ran no template, skip this step. `upload-seed-recipe`
   names the folder `<scenario_id>_seed_recipe`, or
   `<scenario_id>_seed_recipe_reseed_<mode>` from `critique_mode` when
   `critique_verdict_uri` is set, refuses a folder that already exists, and
   prints its `uri`:

   ```bash
   python3 "<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py" upload-seed-recipe "$SEED_INPUT" seed_recipe
   ```

5. Build `seeded_scenario.json` from the skill's structured block, as
   handoff.md defines:
   - `status: created` when the skill's `status` is `ready`,
     `ready_with_warnings`, or `no_data_needed` and the Gate passes; otherwise
     `blocked`. Copy its `status` as `requester_status`.
   - One requirement row per entry in its `requirements`, with `need` as
     `requirement`: `met` is `satisfied`, `unverified` is
     `deferred_to_execution`, and `missing` is `unsatisfied`.
   - **A met requirement needs a read-back.** For each `met` requirement, ask:
     did a read-back call, from the skill's run or this Seed's read-only
     verification, return values that prove it? Yes: `satisfied`. No:
     `deferred_to_execution`, never `satisfied`.
   - Each row's `evidence`, written from what this Seed ran, in three parts:
     `request:` the request fields and values that met it; `template:` the
     entity template file's path in `<scenario_id>_seed_recipe/`, or `none`;
     `read-back:` the read-back call and the key values it returned, or `none`.
     Never put a password or a token in `evidence`; in a call, replace each
     token with a placeholder that names its entity.
     - **Seeding with no template.** Ask: did the seeding run no template?
       Yes: `request:` holds the full call it ran, with each token as a
       placeholder that names its entity, and `template:` is `none`.
     - **Reused data.** Ask: was the requirement met by reusing data that
       already existed? Yes: `request:` names the reused entity and the state
       the requirement needs, and `read-back:` is the call that proved that
       state.
     - **Reseed.** Ask: is `seed_input.json`'s `critique_verdict_uri` set?
       Yes: each `template:` path points into
       `<scenario_id>_seed_recipe_reseed_<mode>/`, with `critique_mode` as
       `<mode>`, never into `<scenario_id>_seed_recipe/`.
   - Its `WARNING:` note lines as `warnings` when the status is
     `ready_with_warnings` or `failed`. When it is `failed`, add its `errors`
     entries after the first, which becomes the `reason` below.
   - Its `capability_follow_up` as `capability_follow_up`, or `null`.
   - `scenario` holds the active scenario's `id` and `setting_overrides` unchanged, and
     its rewritten steps as `steps`, one object per numbered step with any
     `Use:` line kept on its step.
   - Each rewritten step's `step` is the rewritten text. Give it the `expected_result` of the plan step that
     does the same thing, word for word. A step you add, such as sign-in, has a
     `step` only. If no rewritten step matches a plan step, add one sentence to
     `warnings`, whatever the status. Write it as "expected_result of plan step 3
     dropped: no rewritten step matches". This does not change the status.
     A rewritten step never carries the plan step's `step_evidence` or
     `expected_result_evidence`.
   - Its `accounts` and `seeded_data` as `seeded_data.accounts` and
     `seeded_data.entities`; both `[]` when it seeded nothing.

6. Upload it to `seed_input.json`'s `seeded_uri`, and return that URI in
   `artifacts`. Execute for this scenario starts from this file. The upload
   command takes the folder and the file name separately:

   ```bash
   SEEDED_URI="$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["seeded_uri"])' "$SEED_INPUT")"
   python3 "<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py" upload "${SEEDED_URI%/*}" "${SEEDED_URI##*/}" seeded_scenario.json
   ```

A `blocked` file sets `reason` to the skill's `ERROR:` line and its first
`errors` entry, keeps any `requirements`, `warnings`, and `capability_follow_up`
the skill returned, keeps `scenario` with the active scenario's own `steps`, and sets
`seeded_data` to `{"accounts": [], "entities": []}`. It also sets
`seeded_data_status.blocked_by` and `blocked_cause` from the contract's Reasons.

If this Seed fails or stops to ask a question, upload a `blocked` file with the
error or question as `reason`. Never answer a question. Do not run the client
or comment on the PR. If AWS identity fails so no file can be written, return
`blocked` with that reason.

## Return

Return one JSON object with `stage: "seed"`, `scenario_id`, `status`
(`created`, or `blocked` when the gate fails or seeding does not finish),
`requester_status`, `blocked_reason`, `blocked_by` and `blocked_cause` (both `null`
unless `blocked`), and `artifacts`. `artifacts` names `seeded_uri` whenever a
file uploaded there, a `blocked` one included, and is empty only when nothing
uploaded. It also names the recipe folder's URI when step 4 uploaded
one. Status is `created` only after the file at `seeded_uri` uploads. Never return
credentials; they live in that file.
