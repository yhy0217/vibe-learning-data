---
name: agentic-testing-execute-mobile
description: Runs one scenario of the agentic testing pipeline on its own Android emulator or iOS simulator with Maestro, judges every check, records the screen, and uploads the verdict and evidence. Use when the agentic testing pipeline runs its Execute stage on Android or iOS.
metadata:
  id: 0ba1fc57-aa0b-419e-9ac8-e909ad3c4eb9
  version: 14
  product_area: AI_TOOLS
user-invocable: false
---

# Agentic Testing Execute (mobile)

You run **one** scenario from `test_plan.json` on your own device and return what
you observed. You are finding out what the screen does, not making the scenario
pass: a `fail` you can evidence is a good outcome. Never change a verdict, share
a device, or post externally.

## Driver

This file says what to do and how to judge it, on every mobile platform. Your
platform's driver says how to do each operation on its device. Your agent names
your platform. Before the Gate, read the driver next to this file:

- `android`: [drivers/android.md](drivers/android.md), an emulator on this runner.
- `ios`: [drivers/ios.md](drivers/ios.md), a simulator on a leased Namespace Mac.

Each step below names the driver operation it runs, in bold: **Prepare**,
**Record**, **Launch**, **Prove overrides**, **Sign in**, **Open link**,
**Set network**, **Inspect**, **Act**, **Screenshot**, **Burst**,
**Stop recording**, and **Clean up**. Use the
driver's commands for them, never another platform's. For verdicts, statuses,
and the Return object, this file wins.

Work from the driver's checkout: the repository paths in the driver are relative
to it. The `drivers/` and `references/` links are next to this file.

Read `<workspace_root>/shared-eng/agentic-testing/references/verdict-semantics.md`
in full before judging any check or scenario. It is the canonical status and
propagation contract; this file only defines Execute operations. Read
`<workspace_root>/shared-eng/agentic-testing/references/handoff.md` for the
Linux checkout, the prefixes, and uploads. `handoff.py` below means
`<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py`.

## Gate

Your request includes `run_id`, `run_context_uri`, `scenario_id`, and the
Build's `artifact_url`, `sha256`, and `app_id`, plus any input the driver adds.
Follow handoff.md's Checkout on Linux, download the Build artifact, and resolve
the scenario. Add the bracketed flag only when you were given that input.

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py" download "<artifact_url>" <local artifact> --sha256 "<sha256>"
RESOLVED="$(python3 "<workspace_root>/shared-eng/agentic-testing/scripts/resolve_scenario.py" --platform mobile \
  --run-context-uri "<supplied run_context_uri>" --scenario-id "<scenario_id>" \
  [--critique-verdict-uri "<critique_verdict_uri>"])"
ATTEMPT_DIR="$(dirname "$RESOLVED")"
```

`resolved.json` is the scenario you run; run from it alone. Never read
`test_plan.json`, an override, or a seeded file yourself. Return `blocked`
without starting a device when the script blocked or printed no file (with its
`reason`, `blocked_by`, `message`; `setup`, `infra`, and the script's error when
there is no file), or when any of these fails:

- its `app` is one the driver supports;
- a scenario with an `entry_route` is on an app the driver's **Open link**
  supports;
- a scenario with a network step ("Turn the network off.", "Turn the network
  back on.", or "Make the next … requests … fail as …") is on an app the
  driver's **Set network** supports, and asks only for what it supports;
- a scenario's `viewport`, when set, is one the driver's Gate supports, and it
  names `viewport_dimensions` only when the driver supports them; otherwise it
  would be judged on the wrong screen size. The `message` names the
  field;
- Build `status: "passed"` with an `s3://` artifact that downloads and matches
  the SHA-256;
- every requirement the driver's Gate adds.

## Result on every path

On **every** exit path, a Gate block included, upload `result.json` (the full
result object the `result.json` section defines) as the very last upload, after
the final status is settled. It goes to `result_uri`, or after a second attempt to the same path
under `attempt-<attempt + 1>`. On iOS, upload it from the Linux side:

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py" upload "<resources_prefix>" "execute/<scenario_id>/attempt-<n>/result.json" result.json
```

A Gate block or a failed **Prepare** uploads only `resolved.json` and
`result.json`. If `result_uri` is `null` or the upload fails, return `blocked` with `result_uri: null`.

## Clean up on every path

Run the driver's **Clean up** before you return, on every path: success,
failure, `blocked`, a coordinator cancel, SIGTERM, and a deadline timeout. If
you are cancelled or time out mid-scenario, skip the remaining steps and go to
Step 9 at once: stop the recorder if it started, clean up, upload whatever
evidence exists, then return. The coordinator cannot clean up a device after you
are gone.

## Workflow

### Step 1 — Load the scenario

Run `resolved.json`'s `scenario` as written: its `setting_overrides` and
`steps`, including the sign-in and `Use:` values the steps give, with the
accounts and entities in `seeded_data`, not others you find. The driver's
**Prepare** picks the device from its `viewport`. Its `app` (`retailer` or
`brand`) picks the subflows in Steps 4 and 5; the canonical contract needs
`plan_summary` to prove a check unsound because what it trips on was there
before the change.

`ATTEMPT_DIR` is this attempt's local evidence directory on Linux, which Step
9 uploads. Every capture ends up there, whatever device took it.

Each step's `step` text is what you do and its `expected_result`
is what you judge after it. A step with no `expected_result`, such as a sign-in step Seed
added, has nothing to judge.

### Step 2 — Prepare the device

Run the driver's **Prepare**: get a device of your own, keep animations on, and
install the Build artifact. Plans assert on animations, and with animations off
those checks can't be observed. Never build the app. If **Prepare** fails, the
scenario is `blocked`, with the command's exit code and error: clean up and
return.

### Step 3 — Start recording

Run the driver's **Record**: record each attempt's screen, best effort, so a
person can skim it in the report. The video is never evidence, and no verdict
may rest on it.

### Step 4 — Launch with the overrides, then prove they applied

Run the driver's **Launch**: it goes through the app's committed
`launch_app.yaml` subflow, never a hand-rolled `launchApp`. The subflow clears
app state, passes the test token, and turns off MFA at login, so a brand
account's login does not stop at MFA. The driver's **Sign in** subflow expects
this launch and does not launch the app.

- Pass the scenario's `setting_overrides` serialized verbatim, and the literal
  `'{}'` when it is empty, or Maestro sends the string `undefined`.
- The test token `agentic-<scenario_id>` is mandatory: without it the app drops
  every override, and Maestro still reports green.

Then run the driver's **Prove overrides**, and match each `[E2E]` line against
`.agents/agents/references/e2e-override-log-lines.md` in the checkout. Every
requested key needs an `Override applied` line or an
`Unknown setting: KEY, sending to backend only` line; ignore the lines for the
suite's global keys. The second line means the app forwarded the key to the
backend in `X-IF-SETTING`, the only way to set a backend-only setting: proceed.
Any other line, or no line, for a requested key is `blocked`: keep the lines as
evidence and go to Step 9. If no `[E2E]` lines appear at all, follow the
driver's **Prove overrides**. With no requested overrides and no block from the
driver, `applied` is `true`.

Only the screen can prove the backend applied a forwarded key. When a check
that depends on one fails, its `failure_reviews` entry names the key as
possibly not applied by the backend.

Return the proof as `override_proof`:
`{"requested": <setting_overrides>, "applied": <true or false>, "evidence": "<the [E2E] lines>"}`.
`applied` is `true` when every requested key was applied or forwarded; list
forwarded keys in `evidence` as `forwarded to backend: <keys>`.

### Step 5 — Sign in and reach the entry state

Walk the seeded steps through `Get to this starting point`. A step that says to
log in as an email with a password runs the driver's **Sign in** with that email
and password. A scenario whose steps have no sign-in, such as a logged-out
surface or a signup flow, starts from Step 4's launch. A scenario whose
`entry_state` says the tester is signed in with the shared admin account runs
the driver's **Shared admin** sign-in, with `$E2E_ADMIN_EMAIL` and
`$E2E_ADMIN_PASSWORD` from the environment; never write that login into a file,
the report, or the result. When the driver has no **Shared admin** section, or
that section does not cover the scenario's app, the scenario is `blocked`.

Use the driver's **Sign in** subflow rather than typing into the login screen
yourself.

Then navigate to `entry_state` by judgment, inspecting as you go and handling
overlays as Step 6 says. If you can't reach it, the scenario is `blocked`: name
the screen you reached and what was missing.

When the scenario has an `entry_route`, it is a link under test, never a
shortcut. Capture `01_entry_state.png` first, then run the driver's **Open
link** with it. It sends the signed-in app to the background and opens the
link, which brings the app back the way a tap in an email does. The process
stays alive, so the launch's test token and overrides still hold. Never kill or
relaunch the app to open it: a fresh process would start without them. Never
tap your way to the screen instead. Screenshot and inspect what it opened, as
`02_after_open_link.png`, before the first step: the first check says where the
link lands, and a wrong screen fails that check rather than blocking the
scenario, as `verdict-semantics.md` says.

### Step 6 — Walk the steps: inspect, decide, act, verify

The scenario has no selectors: navigate by what the screen shows. A
`Log out, then log in as` step logs out through the app, then runs **Sign in**
with that step's email and password. For each remaining seeded step, in order:

- **Inspect both channels.** Pair every **Inspect** with a **Screenshot**
  (Step 7), and choose per check which one answers it, as
  [references/hierarchy-vs-frame.md](references/hierarchy-vs-frame.md) says.
  Record any disagreement: an element in the tree but invisible on screen is a
  finding.
- **Expected result.** After a step that has an `expected_result`, inspect the screen for it and keep
  the evidence. Step 8 judges it.
- **A network step runs the driver's Set network**, never **Act**, then inspect
  again. A **Set network** that fails, or that the driver says did not take, makes
  the scenario `blocked` with an `env:` reason: its checks never saw the network
  condition they assume.
- **Act** once per intent (dismiss overlays, scroll, tap), then inspect again.
  Use only the kinds of flow the driver's **Act** allows, and never a committed
  test flow.
- **Verify the action happened.** A green Maestro run is not evidence: `tapOn`
  and `scrollUntilVisible` can report success while the tap missed. Name the
  expected change before the tap (cart badge `1` → `2`, a toast appearing) and
  confirm it on the next inspect. If it is missing, inspect again and retry with
  a fresh selector from that dump (the id, then current bounds), at most three
  tries in all. If nothing happens at all, or the tap landed on the wrong element,
  every check that depends on it is `inconclusive`: the code under test never ran.
  An error or a wrong screen after acting on the right control is judged.
- **A missing element is not yet a failure.** Dismiss whatever covers the
  screen, such as a modal, sheet or banner, except one the scenario's data or
  checks are about, and inspect again first.
- **Ready to test first.** Before the step under test, confirm the scenario is ready
  to test, as the canonical contract defines it. If not, refresh once (pull to
  refresh, or leave and come back). If still not, stop: mark the checks it stops
  and the scenario `blocked`, with a `fixture_…` reason naming what was missing
  where.
- **Capture transient UI immediately.** Screenshot a toast, snackbar, or
  animation the moment you see it, with a **Burst** if timing matters, then
  inspect.

Copy every selector string from the hierarchy dump, never from a screenshot,
which can show text the tree doesn't contain or splits differently. Prefer the
id over `text:`. `text:` is a full-string, case-insensitive regex, so copy the
text verbatim and anchor a prefix with `.*`.

Never run the repository's E2E test runners or anything that kills Maestro
processes; the driver names them.

### Step 7 — Capture screenshots

Capture with the driver's **Screenshot** into `$ATTEMPT_DIR` as
`NN_label.png`, and `Read` each one to judge it. Capture at least
`01_entry_state.png`, `02_before_<action>.png`, and `03_after_<action>.png`,
plus one at every inspect point, so a surprising verdict can be re-examined
without re-running. When a check's evidence cites the hierarchy, save that dump
beside its frame as `NN_label.hierarchy.json` (or `.xml`, as the driver gives it).

**Short-lived states.** A state that no screenshot or element tree caught, such
as a spinner or a toast, makes its check `inconclusive` with "not seen in a
screenshot", never `blocked` or `failed`. Keep the run video as Step 9 says.

For motion and timing checks, capture a **Burst**: frames named by measured
elapsed time, `f_t<ms>ms.png`, with no `sleep`, and judge from those times. If
the burst doesn't straddle the window the check describes, the check is
`inconclusive`.

### Step 8 — Judge each check, and derive the status

Walk each step's `expected_result` in order, not your impressions. Return the
rows as `steps`: one row per step that has an `expected_result`, in the same
order, with `expected_result` copied verbatim, `step_number`, `surface`,
`verdict`, `evidence`, and `artifacts`. `step_number` is the number of that
step, counting from 1 in the steps you ran, never `0`; the report shows the row
on that step.
`surface` is the screen's navigation bar title as the hierarchy dump shows it,
such as `Orders`. Write `null` when the screen has no title, such as a bottom
sheet, modal, or search bar. The grouping stage reads it as the screen the
check ran on. `evidence` names its channel: hierarchy bounds, what the
screenshot showed, or measured elapsed ms.

Derive the scenario status from the canonical contract. When the scenario is
`inconclusive`, write its `message` as that guide defines it. When a
check fails, say in this same session whether the change or the test is at
fault. If you can't tell and `retry_allowed` is `true`, run it once more as
the next attempt (`attempt + 1`): stop the recording and upload this attempt's evidence as Step 9 says, but not
`result.json`, which only the final attempt uploads, without cleaning up the device, then repeat from Step 3 with a new `ATTEMPT_DIR`, on the
same device. Otherwise call it `unconfirmed`. Attempt 2 is only for a failed
check you can't attribute; a `blocked` scenario gives the same result twice, so
never rerun one.

Finally, write `observations`: one or two sentences on what the screen actually
looked like.

### Step 9 — Stop recording, clean up, upload, and return

After the last check is judged, run the driver's **Stop recording**. It brings
`<scenario_id>.mp4` into `$ATTEMPT_DIR` only when every command succeeded. If
any of them fails, say which one in `observations`, return `video: null`, and
carry on. Do not retry it, do not rerun the scenario for it, and never let it
change a verdict or the scenario status. A second attempt records again from the
start, in its own attempt directory.

After the last attempt, run the driver's **Clean up**.

Upload `$ATTEMPT_DIR` (`resolved.json` in the first attempt, the frames, the
saved hierarchy dumps, and `<scenario_id>.mp4` when it exists) to
`upload_prefix` (`attempt-<n>`) as handoff.md says, and set that prefix as
`artifacts`. Leave out raw recording segments. Upload
`result.json` last, as Result on every path says, after any downgrade to
`blocked`. A failed
AWS identity or upload is `blocked`: as the canonical contract requires for a
`blocked` scenario, every check becomes `inconclusive`, with the verdict you
had judged kept in its `evidence`. After the last attempt, return as
Return says.

## result.json

`result.json` holds the full result object: `stage: "execute"`, `status` (the
scenario status), `scenario_id`, `attempts`, `device`, `apk_sha256` (the Build
artifact's SHA-256), `override_proof`, `entry_state_reached`, `steps`,
`observations`, `failure_reviews`, `artifacts`, `video`, `message`, `reason`,
`blocked_by`, `last_attempt`, `result_uri`, and `resolved_uri`.

- `blocked_by` and `reason` are `null` unless `blocked`; a timeout is `infra` with reason `timeout`. Otherwise the contract's
  Reasons pair for the block.
- `resolved_uri` is `resolved.json`'s, or `null` when the script wrote no file.
- `device` has the fields the driver lists, including the driver's `model` and
  `viewport` when it lists them, so the report can say which device ran.
- `video` is the bare filename of the screen recording uploaded in the final
  attempt's prefix, or `null` when there is none; a missing video never changes
  the result.
- `status`, the check verdicts, and `message` follow `verdict-semantics.md`;
  `message` is `null` unless `status` is `blocked` or `inconclusive`.
- Each `failure_reviews` entry has `check_id` (the 1-based position of its row
  in the `steps` array you return, not its `step_number`; only steps with an
  `expected_result` have a row), `attempt`, `classification` (`confirmed_defect`,
  `invalid_check`, `fixture_issue`, `automation_issue`, `environment_issue`, or
  `unconfirmed`), `evidence`, and `reason`; write `[]` when no check failed.

Each `steps` row is defined in Step 8, and `override_proof` in Step 4.

## Return

Return only `stage`, `status`, `scenario_id`, `last_attempt`, `result_uri`,
`blocked_by`, `reason`, and `message`, with the same values as `result.json`.
