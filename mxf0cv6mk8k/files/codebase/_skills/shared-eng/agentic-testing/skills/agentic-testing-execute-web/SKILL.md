---
name: agentic-testing-execute-web
description: Runs one scenario of the agentic testing pipeline in its own browser against its own web server, judges every check, records the screen, and uploads the verdict and evidence. Use when the agentic testing pipeline runs its Execute stage on web.
metadata:
  id: 6d0c1f0e-3a4b-4b7e-9d52-8f1a7c2e5b94
  version: 10
  product_area: AI_TOOLS
user-invocable: false
---

# Agentic Testing Execute (web)

`<AT>` is the `agentic-testing` directory this skill sits in. You run **one** scenario from `test_plan.json` in your own browser, against your own server, and return what you observed. You are finding out what the page does, not making the scenario pass: a `fail` you can evidence is a good outcome. Never change a verdict, share a browser or server, or post externally.

## Driver

`references/driver.md` says how to do each operation, in bold below: **Prepare**, **Prove the test token**, **Set overrides**, **Prove overrides**, **Sign in**, **Judge browser-only checks**, **Record**, **Inspect**, **Act**, **Screenshot**, **Check email**, **Stop recording**, and **Clean up**. For verdicts, statuses, and the Return object, this file wins.

Read `<AT>/references/verdict-semantics.md` in full before judging any check or scenario. It is the canonical status and propagation contract; this file only defines Execute operations. `<AT>/references/handoff.md` covers the checkout, the prefixes, and uploads.

## Gate

Your request includes `run_id`, `run_context_uri`, and `scenario_id`. Note `STARTED_AT=$(date +%s)`, then follow handoff.md's Checkout in frontend, and resolve the scenario. Add the bracketed flag only when you were given that input.

```bash
export RUN_ID="<supplied run_id>"
RUN_JSON="$(python3 <AT>/scripts/setup_run.py fetch --locator "<supplied run_context_uri>")"
ROOT="$(jq -r .workspace_root "$RUN_JSON")"
HANDOFF="python3 $ROOT/shared-eng/agentic-testing/scripts/handoff.py"
RESOLVED="$(python3 <AT>/scripts/resolve_scenario.py --platform web \
  --run-context-uri "<supplied run_context_uri>" --scenario-id "<scenario_id>" \
  [--critique-verdict-uri "<critique_verdict_uri>"])"
ATTEMPT_DIR="$(dirname "$RESOLVED")"
WORK="$(dirname "$ATTEMPT_DIR")"
```

`WORK` is `/tmp/agentic-testing-<RUN_ID>/<scenario_id>`; everything of yours lives there.

`resolved.json` is the scenario you run; run from it alone. Never read `test_plan.json`, an override, or a seeded file yourself. Return `blocked` without starting a server or browser when the script blocked or printed no file (with its `reason`, `blocked_by`, `message`; `setup`, `infra`, and the script's error when there is no file).

You have `timeout_minutes` (`run.timeouts_minutes.execute`) minutes in total, covering the checkout, the script, server start, and the test. Check the clock before each step. At the deadline, skip the remaining steps and go to Step 8 at once; the scenario is `blocked` with a `blocked_reason` that starts `Timed out after <N> minutes`, which is how the coordinator tells a timeout from other blocks. Never rerun after a timeout.

## Result on every path

On **every** exit path, a Gate block included, upload `result.json` (the full result object the `result.json` section defines) as the very last upload, after the final status is settled. It goes to `result_uri`, or after a second attempt to the same path under `attempt-<attempt + 1>`:

```bash
$HANDOFF upload "<resources_prefix>" "execute/<scenario_id>/attempt-<n>/result.json" result.json
```

A Gate block or a failed **Prepare** uploads only `resolved.json` and `result.json`. If `result_uri` is `null` or the upload fails, return `blocked` with `result_uri: null`.

## Clean up on every path

Run the driver's **Clean up** before you return, on every path: success, failure, `blocked`, a coordinator cancel, SIGTERM, and a deadline timeout. Stop the recording first if it started. The coordinator cannot stop your server or browser once you are gone.

## Workflow

### Step 1 — Load the scenario

Run `resolved.json`'s `scenario` as written: its `setting_overrides` and `steps`, including the sign-in and `Use:` values the steps give, with the accounts and entities in `seeded_data`, not others you find. Its `required_apps` names the apps to serve, or `app` alone when it has none. The canonical contract needs `plan_summary` to prove a check unsound because what it trips on was there before the change. Step 8 uploads `ATTEMPT_DIR`.

Each step's `step` text is what you do and its `expected_result` is what you judge after it. A step with no `expected_result`, such as a sign-in step Seed added, has nothing to judge.

### Step 2 — Prepare

Run **Prepare**: start your own server, then a browser session of your own at the right viewport, with the test token `agentic-<scenario_id>` set and proved by **Prove the test token**; a token that does not hold is a **Prepare** failure. Never start a server any other way, and never build the app in `build` mode. If **Prepare** fails, the scenario is `blocked`, with the `blocked_reason` **Prepare** defines, which names the failure's `cause`: clean up and return, since no evidence is recorded or uploaded yet, so upload only `resolved.json` and `result.json`, as Result on every path says.

### Step 3 — Set the overrides and check them

1. Run **Set overrides** with the scenario's `setting_overrides`, then **Prove overrides**.
2. If a requested key is missing or has a different value, the scenario is `blocked`. Use what the page showed as evidence, and go to Step 8. Do not sign in or run the steps.
3. If there are no requested overrides, `applied` is `true`.
4. If the scenario has a `country`, set it as `<AT>/references/browser-country-override.md` says, before opening the entry route.

Keep the proof as `override_proof`: `{"requested": <setting_overrides>, "applied": <true or false>, "evidence": "<what the status page showed>"}`.

### Step 4 — Sign in, record, and reach the entry state

Walk the seeded steps up to `entry_state`. A step that says to log in as an email with a password runs **Sign in** with that email and password. A scenario whose steps have no sign-in, such as a logged-out page, starts logged out.

Then run **Record**, so the recording starts after sign-in and overrides: it is best effort, and a person skims it in the report. The video is never evidence, and no verdict may rest on it.

Then open the scenario's `entry_route` when it has one, and navigate from there to `entry_state` by judgment, inspecting as you go. If you cannot reach it, the scenario is `blocked`: name the page you reached and what was missing.

### Step 5 — Walk the steps: inspect, decide, act, verify

The scenario has no selectors: navigate by what the page shows. A `Log out, then log in as` step logs out through the app, then runs **Sign in** with that step's email and password. A step that signs in to a page whose own login form is under test types into the form instead. For each remaining seeded step, in order:

- **Inspect both channels.** Pair every **Inspect** with a **Screenshot** (Step 6). The accessibility tree answers what exists, its text, and its state; the screenshot answers what a person would see: overlap, clipping, color, layout. Choose per check which one answers it, and record any disagreement: an element in the tree but invisible on screen is a finding.
- **Act** once per intent (dismiss overlays, scroll, click, fill), then inspect again.
- **Verify the action happened.** A command that succeeds is not evidence: a click can land on the wrong element. Name the expected change before the action (a badge from `1` to `2`, a toast appearing, a route change) and confirm it on the next inspect. If it is missing, inspect again and retry with a fresh reference, at most three tries in all. If nothing happens at all, or the click landed on the wrong element, every check that depends on it is `inconclusive`: the code under test never ran. An error or a wrong screen after acting on the right control is judged.
- **A missing element is not yet a failure.** Dismiss the known overlays (cookie banner, modals) and inspect again first.
- **Language.** With a `locale`, apply the language override `entry_state` names, or the app's language control, before the first step. Take the URL prefix from the page after it (`getLocalePrefix` in `packages/core/browser-routing/src/core/util.ts`), never from the locale code. On a URL you type, add that prefix, if any, and keep the path, query, and hash; never rewrite external links, language-switch links, or the app's own links and redirects. After each page change, confirm the language: the control string shows translated, and `document.documentElement.lang` names the locale. Backend copy is not proof. If the language is lost before the step under test, apply the override again once and note it in `observations`; if it does not hold, the scenario is `blocked`. After that step, a translated-copy check on that page is `inconclusive`. English is a translation `fail` only on a confirmed page.
- **Ready to test first.** Before the step under test, run **Prove the test token**, then confirm the scenario is ready to test, as the canonical contract defines it. If not, reload once. If still not, stop: mark the checks it stops and the scenario `blocked`, with a `fixture_…` reason naming what was missing where.
- **Expected result.** After a step that has an `expected_result`, inspect the screen for it and keep the evidence. Step 7 judges it.
- **Capture transient UI immediately.** Screenshot a toast or animation the moment you see it, then inspect.

A check about an email runs **Check email** after the steps that send it.

### Step 6 — Capture screenshots

Capture with **Screenshot** into `$ATTEMPT_DIR` as `NN_label.png`, and `Read` each one to judge it. Capture at least `01_entry_state.png`, `02_before_<action>.png`, and `03_after_<action>.png`, plus one at every inspect point, so a surprising verdict can be re-examined without re-running. When a check's evidence cites the accessibility tree, save that snapshot beside its frame as `NN_label.snapshot.txt`.

**Short-lived states.** A state that no screenshot or accessibility snapshot caught, such as a spinner or a toast, makes its check `inconclusive` with "not seen in a screenshot", never `blocked` or `failed`. Keep the run video as Step 8 says.

For motion and timing checks, capture frames named by measured elapsed time, `f_t<ms>ms.png`, and judge from those times. If the frames do not straddle the window the check describes, the check is `inconclusive`.

### Step 7 — Judge each check, and derive the status

Walk each step's `expected_result` in order, not your impressions, judging the kinds **Judge browser-only checks** names the way it says. Return the rows as `steps`: one row per step that has an `expected_result`, in the same order, with `expected_result` copied verbatim, `step_number`, `surface`, `verdict`, `evidence`, and `artifacts`. `step_number` is the number of that step, counting from 1 in the steps you ran, never `0`; the report shows the row on that step. `surface` is the path of the page's URL when you judged the check, with no origin, query, or fragment, such as `/brand-portal/my-shop/products/p_abc12345`; the grouping stage reads it as the page the check ran on. `evidence` names its channel: the accessibility tree, what the screenshot showed, the page URL, or measured elapsed ms.

Derive the scenario status from the canonical contract. When the scenario is `inconclusive`, write its `message` as that guide defines it. When a check fails, say in this same session whether the change or the test is at fault. If you cannot tell and `retry_allowed` is `true`, run it once more as the next attempt (`attempt + 1`): run **Stop recording** and upload this attempt's evidence as Step 8 says, but not `result.json`, which only the final attempt uploads, without cleaning up, then repeat from Step 3 with a new `ATTEMPT_DIR`, against the same server. Otherwise call it `unconfirmed`. Attempt 2 is only for a failed check you cannot attribute; a `blocked` scenario gives the same result twice, so never rerun one.

Finally, write `observations`: one or two sentences on what the page actually looked like.

### Step 8 — Stop recording, clean up, upload, and return

After the last check is judged, run **Stop recording**. It brings `<scenario_id>.webm` into `$ATTEMPT_DIR` only when it succeeded. If it fails, say so in `observations`, return `video: null`, and carry on. Do not retry it, do not rerun the scenario for it, and never let it change a verdict or the status. A second attempt records again from the start, in its own attempt directory.

After the last attempt, run **Clean up**.

Upload `$ATTEMPT_DIR` (`resolved.json` in the first attempt, the screenshots, the saved snapshots, `<scenario_id>.webm` when it exists, and any email text) to `upload_prefix` (`attempt-<n>`) with `$HANDOFF upload`, and set that prefix as `artifacts`. Leave out `server.log`. Upload `result.json` last, as Result on every path says, after any downgrade to `blocked`. A failed AWS identity or upload is `blocked`: as the canonical contract requires for a `blocked` scenario, every check becomes `inconclusive`, with the verdict you had judged kept in its `evidence`.

## result.json

`result.json` holds the full result object: `stage: "execute"`, `status` (the scenario status), `scenario_id`, `attempts`, `server_url`, `projects`, `override_proof`, `entry_state_reached`, `steps`, `observations`, `failure_reviews`, `artifacts`, `video`, `message`, `reason`, `blocked_by`, `last_attempt`, `result_uri`, and `resolved_uri`.

- `server_url` and `projects` are what **Prepare** printed.
- `resolved_uri` is `resolved.json`'s, or `null` when the script wrote no file.
- `blocked_by` and `reason` are `null` unless `blocked`; a timeout is `infra` with reason `timeout`. Otherwise the contract's
  Reasons pair for the block.
- `video` is the bare filename of the recording uploaded in the final attempt's prefix, or `null` when there is none; a missing video never changes the result.
- `status`, the check verdicts, and `message` follow `verdict-semantics.md`; `message` is `null` unless `status` is `blocked` or `inconclusive`.
- Each `failure_reviews` entry has `check_id` (the 1-based position of its row in the `steps` array you return, not its `step_number`; only steps with an `expected_result` have a row), `attempt`, `classification` (`confirmed_defect`, `invalid_check`, `fixture_issue`, `automation_issue`, `environment_issue`, or `unconfirmed`), `evidence`, and `reason`; write `[]` when no check failed.

Each `steps` row is defined in Step 7, and `override_proof` in Step 3.

## Return

Return only `stage`, `status`, `scenario_id`, `last_attempt`, `result_uri`, `blocked_by`, `reason`, and `message`, with the same values as `result.json`.
