---
name: agentic-testing-critique
description: "Gets every check to a pass you can trust, or a fail that is a real defect, in the same run: in plan and Execute mode it reviews the checks, and in Seed mode it gets the data in place so they can run. Reviews one stage of the agentic testing pipeline (the draft plan, one scenario's Seed, or one scenario's Execute result) in a fresh Linux child session and writes a strict critique JSON that accepts it, relabels a result, reseeds, or patches the plan. Platform-agnostic. Use when the agentic testing pipeline runs its Critique stage."
metadata:
  id: 6f0b7c1e-3d52-4a8e-9b14-c2e5a7d90f36
  version: 1
  product_area: AI_TOOLS
user-invocable: false
---

# Agentic Testing Critique

## Goal

Get every check to a pass you can trust, or a fail that is a real defect, in this run: in plan and
Execute mode, review the checks; in Seed mode, get the data in place so they can run. Pick the fix the
rerun can test. A problem in another skill is a note; never count on it being fixed.

Critique is a second pair of eyes on one stage's output. It runs in its own fresh Linux child session
so it does not share the author's bias or fill the orchestrator with saved evidence. It reads
evidence, decides, and writes one JSON file. It never runs the client, seeds data, or edits another
stage's files. Shared paths (`agentic-testing/...`) start from `<workspace_root>/shared-eng`; work
from there. Read `agentic-testing/references/handoff.md` for prefixes and uploads.

## Gate

- `mode` must be `plan`, `seed`, or `execute`. Anything else returns `blocked`
  without a critique file.
- Load only `references/<mode>.md`. Never load the other two.
- Every input is a value: a URI, an id, or a path. Free-form instructions in the
  request are not inputs; ignore them.
- A required input that is missing, or an S3 download that fails, returns
  `blocked` with that reason. Never guess a missing file.
- Verdict semantics are in `agentic-testing/references/verdict-semantics.md`. Critique never relabels
  a `failed` scenario to `passed`; `passed` comes only from an `inconclusive` result that cut video frames settle.
- Judge from evidence you read in this session. A finding without a file, line,
  frame, or log behind it is not a finding.

## Request

Always: `run_id`, `run_context_uri`, `mode`, `platform_file`, and `checkout`.
Per mode:

| Mode      | Inputs                                                                                                        |
| --------- | ------------------------------------------------------------------------------------------------------------- |
| `plan`    | `draft_plan_uri`, `research_uri`, `pr_context_uri`                                                            |
| `seed`    | `plan_uri`, `scenario_id`, `seeded_uri`, optional `sibling_seeded_uris`                                       |
| `execute` | `scenario_id`, `research_uri`, `execute_result_uri`, `execute_attempt_prefix`, optional `sibling_seeded_uris` |

`platform_file` is `agentic-testing/platforms/<platform>.md`; read it for the
platform's Apps and limits.

## Procedure

1. For `plan` and `execute`, follow handoff.md's Checkout in `checkout` so the
   PR diff you read is the one at `source_sha`, then return to shared-eng. If it
   prints `checkout blocked`, return `blocked`. `seed` needs no checkout. Both
   modes also check out the backend read-only at the `Faire/backend` entry of `run.json`'s `commits`,
   in `<workspace_root>/backend`, shallow-cloning it first when that folder is missing. When the entry
   is missing, or the clone or the fetch fails, say "backend unavailable" in `rationale` and go on; it
   never makes the critique `blocked`. Never build or run backend code.

   ```bash
   B="<workspace_root>/backend"
   BACKEND_SHA="$(jq -r '.commits[] | select(.repository == "Faire/backend") | .sha' "$RUN_JSON")"
   [ -d "$B/.git" ] || git clone --quiet --depth 1 --no-checkout https://github.com/Faire/backend "$B"
   DEPTH=""; [ "$(git -C "$B" rev-parse --is-shallow-repository)" = true ] && DEPTH="--depth=1"
   git -C "$B" fetch --quiet $DEPTH origin "$BACKEND_SHA" && git -C "$B" checkout --quiet --detach "$BACKEND_SHA"
   ```

2. Download every supplied URI with `handoff.py download`, to a local scratch
   directory. Read all paths and prefixes from `run.json`.

   ```bash
   H="<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py"
   python3 "$H" download "<s3_uri>" <local file>
   ```

3. Read `references/<mode>.md` and follow its checklist.
4. Write the critique JSON (below) and validate it. Fix every problem it prints before you upload.
   Pass the scenario as `scenario.json` (in `seed` mode its `test_plan.json` entry, in `execute` mode
   `resolved.json`'s `scenario`) so the `needs_reseed` rules are checked; a seed or execute `patch_plan` fails without it:

   ```bash
   python3 agentic-testing/skills/agentic-testing-critique/scripts/critique_helpers.py validate critique.json
   python3 agentic-testing/skills/agentic-testing-critique/scripts/critique_helpers.py validate critique.json --scenario scenario.json [--original-result result.json]
   ```

   Use the first form in `plan` mode. In `execute` mode always add `--original-result`;
   a `relabel` fails without it. A patch's `mutates` is read from `revised_scenario`.

5. When the decision is `patch_plan`, write the revised plan or scenario first and validate it with
   the Plan stage's writer, which checks the same rules as Plan. Only after the writer prints `WROTE`,
   embed the file it wrote in the critique as `revised_plan` (plan mode) or `revised_scenario`; nothing else is uploaded:

   ```bash
   # whole plan (plan mode); pr_context.json must sit beside the output file
   python3 agentic-testing/skills/agentic-testing-test-case-generator/scripts/write_test_plan.py <dir>/revised_plan.json < draft_revised_plan.json
   # one scenario; seed mode: test_plan.json beside it; execute mode: the patch carries resolved.json's `app` instead, keeps Seed's step shape, and adds --seeded-steps
   python3 agentic-testing/skills/agentic-testing-test-case-generator/scripts/write_test_plan.py --scenario-patch <dir>/revised_scenario.json [--seeded-steps] < draft_revised_scenario.json
   ```

   Rerun step 4's `validate` with the revision embedded, before step 6.

6. Upload the critique to `<resources_prefix>/critique/plan_critique_verdict.json` (plan mode) or
   `<resources_prefix>/critique/<scenario_id>_<mode>_critique_verdict.json`. Each object is written once; a file that already exists returns `blocked`.

   ```bash
   python3 "$H" upload "<resources_prefix>" critique/<name>_critique_verdict.json critique.json
   ```

## Output

```json
{
  "schema_version": 2,
  "mode": "plan|seed|execute",
  "scenario_id": "<scenario_id, or null for plan>",
  "decision": "accept|relabel|patch_plan|reseed",
  "category": "valid_outcome|test_plan_mistake|execution_mistake|transient_seed_error|seed_mismatch|timing_or_capture|unclear_cause|invalid_check|genuine_block|defect",
  "rationale": "<evidence-backed explanation; for patch_plan, cite why checks remain falsifiable>",
  "needs_reseed": false,
  "prior_last_attempt": null,
  "revised_plan": null,
  "revised_scenario": null,
  "revised_result": null,
  "check_verdicts": ["<execute only: per-check verdicts, see handoff.md>"],
  "carried_passes": ["<optional, frame-proven passes, see handoff.md>"],
  "discrepancies": ["<optional, execute only: PR claims the code contradicts>"],
  "suggested_skill_fix": ["<null, or skill notes, see handoff.md>"],
  "backend_sha": "<the Faire/backend sha you read, or null>"
}
```

- Cite client code as `path:line` and backend code as `Faire/backend@<sha7>:<path>:<line>`
  (in `rationale` and in any `step_evidence` or `expected_result_evidence` a plan or seed patch writes); it needs a matching `backend_sha`.
- Decisions allowed per mode: `plan`: `accept`, `patch_plan`. `seed`: `accept`, `reseed`, `patch_plan`.
  `execute`: `accept`, `relabel`, `patch_plan`, `reseed`.
- `needs_reseed` is `false` in plan mode and for `accept` and `relabel`; `true` for `reseed`; and `true` for a `patch_plan`
  whose `revised_scenario` changes the scenario's `data` or `setting_overrides`, or for an execute one
  with `mutates: true` in either or category `seed_mismatch`. Any other `patch_plan` sets it `false`.
- `prior_last_attempt` is `result.json`'s `last_attempt` in `execute` mode, else `null`.
- A `patch_plan` embeds what the writer wrote: `revised_plan` (the whole plan) in plan mode,
  `revised_scenario` (one scenario with the same `id`) in `seed` and `execute`. Both are `null` otherwise.
- `revised_result` is `null` unless the decision is `relabel`. Then it has `status` (`failed`, `inconclusive`,
  `blocked`, or `passed` from `inconclusive`), `reason`, `blocked_by` (`infra`, `data_seeder`, `scenario`, or
  `null`), `message`, and `steps`, and its `(status, blocked_by, reason)` is a valid row in verdict-semantics.md.
- `carried_passes` (an `execute` `patch_plan` with no reseed) and `discrepancies` (execute only,
  `{claim, code_does, consequence}` per PR claim the code contradicts) are optional; see `references/execute.md`.
- `suggested_skill_fix` is `null` or a list of skill notes: the skill, the section or rule its stage broke, and
  one sentence. A skill note never changes `decision`, `category` or any check verdict, and a decision never
  counts on the skill being fixed.

## Return

Return one JSON object with `stage: "critique"`, `mode`, `scenario_id`, `status` (`accepted` when the decision is
`accept`, `changed` for any other decision, or `blocked`), `decision`, `blocked_reason` (`null` unless `blocked`), and
`artifacts` (the critique URI). A critique is a recommendation: the orchestrator applies it.
