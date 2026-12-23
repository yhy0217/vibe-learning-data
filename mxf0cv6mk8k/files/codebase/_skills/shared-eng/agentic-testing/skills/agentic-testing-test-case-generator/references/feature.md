# Feature plans

How a feature run's research becomes scenarios. The Plan skill's Gate loads this file when
`run.json.run_type` is `feature`; it adds to the Plan skill's rules and replaces only what it says it
replaces. There is no pull request and no diff: the source of what to test is the summary and the
structured fields Research wrote
(`<workspace_root>/shared-eng/agentic-testing/skills/agentic-testing-research/references/feature.md`
defines both). Plan never opens the documents or the designs the summary came from; it reads
the code only for what the Plan skill says to settle from it (the exact screen and `required_apps`).

## Gate additions

- `PLAN_DIR` is `"$RUN_DIR/plan"`; create it. A feature run has no PR context command, no `PR`, and no
  `pr_context.json`.
- Read the run's `viewport` (`desktop`, `mobile`, or `both`) from `run.json.feature`. A run with no
  `feature` object uses `both`. The run has no test count or edge-case switch: a feature run follows the
  PR test-sizing policy, so the list below sets the size.
- Read `research.md` in full, and `research.json`. Read each file `research.json`'s `artifacts` names
  and the summary points at: `acceptance-criteria.md` (design constraints, not a second test spec
  library) and each `loom/*-transcript.md` (timestamped flows the summary cites). Native research files
  are read only for the native bundles below.
- A `research.json` whose `testable` is not `true` is the Plan skill's `skipped`.

## From the summary to the plan

Each part of the summary becomes plan inputs as follows.

- **User workflows / journeys** are the user journeys and entry points. Start each scenario at the
  entry route of its project (`apps`, `projects`), and never deep-link past it for a multi-step flow.
- **Core behaviors** (frontend and API subsections) are what earns scenarios. Each named component
  was verified by Research; use its names only to understand the behavior, never in a scenario.
- **Triggers and transitions** rows each join the list below. A row tagged `[not verified — high
risk]` ranks first in its tier. A scenario performs the trigger and checks the output. Plan one
  multi-step journey for a chain of transitions, so the scenario reaches the end state through the
  actions the code wires in. Rows that share an output and an action are one scenario. Skip a row that
  a unit or component test already covers well, and record it as `Excluded — <reason>: <row>` in
  `plan_summary`.
- **Settings involved** (`settings`) are the `setting_overrides` keys, each key from `research.json`
  only. A setting marked "no frontend read path" is excluded from the plan on purpose: name it in
  `plan_summary` as `Excluded — no frontend read path: <key>`.
- **Design decisions** constrain expected behavior: use them to decide what counts as a bug and what is
  intended when you plan edge cases. A numeric or time threshold, or a multi-outcome rule, stated here,
  in Core behaviors, or in an in-scope test spec row, carries through verbatim: see Boundaries below.
  A threshold that appears only in Figma Gherkin (`acceptance-criteria.md`) or in Design acceptance
  criteria is not one: never plan a boundary pair or a destination check from it.
- **Design acceptance criteria** and **Loom walkthrough notes** are supplementary design evidence for
  bug-versus-intent judgment and for leftover scenarios only. Never rank them ahead of an in-scope test
  spec row, and add a scenario they inspire only in leftover slots of the size below.
- **Discrepancies** are test-worthy behavior like any other. Plan scenarios for `code_differs`,
  `code_only`, and `status_stale` entries against what the code does, never the stale claim; a
  `status_stale` entry ("Not planned", "Already built") is never a reason to skip a behavior. Plan no
  scenario that expects a `spec_only` behavior. Skip a `[Web]` entry that only repeats a Core behaviors
  item. The exception is a test spec destination (Destinations below), which wins over shipped code.
- **Open questions for the author/DRI** are not planned to run. Each is a blocked scenario whose
  `blocked_reason` is `Excluded — no evidence found, pending author confirmation: <question>`, never
  inventing an expected behavior.
- **Localization evidence** (`localization`): when `triggered` is `true`, plan one `strings` scenario for
  the copy, phone behavior, or amount. With an evidence-backed locale in `evidence_backed_locales`,
  switch to it and check the translated text (the Plan skill's locale rules apply). With "none found" or
  "UNVERIFIED", validate the default-language copy and state the limitation in `plan_summary`.
- **Per-client research**: plan web scenarios from the web column, the `[Web]` subsection, the `[Web]`
  labelled lines, and unlabelled journeys that no other client's column or subsection holds. Every
  other client's labelled item is excluded with `native_app_only`. Do not use another client's text,
  timing, layout, or minimum app version as an expectation.
- **Test spec cases** become scenarios as Test specs below says. **Test fixtures** become `data` for
  the scenarios planned from spec rows.
- **Viewport**: plan a viewport scenario only when Core behaviors or Design decisions explicitly describe
  responsive or viewport behavior; never from the feature's name. With `viewport` `desktop` set
  `viewport` to `desktop`, with `mobile` to `mobile`, and with `both` put the happy path at both. A
  viewport change is its own scenario, never a step.
- **Entity-state gates** (`entity_state_gates`): put each record's `required_fixture_state`, in plain
  English, in the `data` of the scenario that reaches the gated page, and in `entry_state` when it changes
  where the tester starts. A gate with nowhere to land is a plan error, and one with `server_chosen:
true` never goes in `data` (the Plan skill's self-picking rule). Skipping a gate is a plan error. The
  records matter more on a feature run, because a research summary describes the feature and is less
  likely than a diff to mention the shell code that removes an item.
- **Backend findings** (`backend_investigation`, when present): a finding whose rule has a non-null
  `feTrigger` and changes a journey (a hidden branch, eligibility, a destination) earns a `branch` or
  `boundary` scenario driven by that trigger. Skip error codes and field-format rules: one scenario per
  digest error code is not the plan. For a `null` trigger, its scenario is blocked, with `blocked_reason`
  `Excluded — backend rule confirmed, no known FE trigger: <description>`.

## Sizing

List the independently testable, user-visible cases first, then pick the number: never pick a count and
invent cases to fill it.

1. **List** the cases from the summary: core happy paths and journeys; combined eligibility and fixture
   states; destination-sensitive clicks; documented threshold pairs; backend findings that change a
   journey; and rows of Triggers and transitions. Skip cases that unit or component tests already cover
   well; keep one only when the failure shows up in a full session (routing, eligibility, destination,
   multi-step state). Never list field-format or error-code permutations.
2. **Rank**, high to low: (1) destination, routing, and eligibility, including combined states; (2)
   documented thresholds, journey-changing backend findings, and trigger rows or transitions that change
   a derived output or reach an end state; (3) remaining functional and evidence-backed regression; (4)
   generic input fuzzing. With a test spec, in-scope spec rows rank ahead of everything else, and the
   other cases only fill leftover slots, and are skipped when a spec row already checks the same thing.
3. **Size**: the list, as the PR sizing policy has it: no fixed limit, never padded. Boundary pairs,
   journey-changing backend findings, and destination scenarios sit inside the list, never on top of
   it. Generic edge cases (`edge`) are off.
4. Count spec work in scenarios, not rows: a scenario that covers several rows counts once. No spec
   scenario is left out for size, and no spec row is dropped for a non-spec case. Never merge rows to fit.

Record the result in `plan_summary`: `Effective: N (list=…, spec_rows=…)`.

## Test specs

Each in-scope spec row is its own scenario by default, keyed by its ID in the scenario's
`spec_case_ids` (a list, in spec order) and named in its `title`. Its expected results use the first rule that
matches:

1. **`likely_bug`**: the spec's "Expected" result. Prefix the title with `[LIKELY BUG <ID>]`. A matching
   failure is the product bug; never change the check to assert what the code does.
2. **Destination**: the spec's destination, even when shipped navigation disagrees.
3. **Names a Discrepancy**: the shipped behavior the Discrepancy describes.
4. Otherwise the row's "expect" text.

Rows may share a scenario only when they are consecutive in the spec on the same fixture, actor, and
viewport, the later row starts from the earlier row's end state, and each keeps its own steps and
checks. Different outcomes on the same control stay separate. An excluded row has no scenario: list it
in `plan_summary` (`Excluded — native_app_only: N1`).

**Destinations.** For a clickable eligibility row (Payment terms, OwF, ACH, Verify account) or an ad
call to action whose next surface depends on fixture state, click it and check the next observable
surface: a URL when the click navigates, otherwise the next page, panel, or in-place state. Do not
require a URL change when the UI stays on the route. "Row is visible" is not enough when a next surface
exists. Combined gates are separate scenarios when the source documents that the next surface
short-circuits on the combination. Rank these `P1`. A test spec ID that names a destination wins over
shipped navigation; otherwise use shipped navigation, routing the summary names, or the next in-place
UI the code shows. Never invent a URL from a PRD, an open question, or a stale claim.

A row Research could not run in a browser has no runnable scenario:

- A row that needs a change that is not merged yet is a blocked scenario, with `blocked_reason`
  `Not ready to test: <change>`.
- A row whose main outcome the tester cannot check (SMS, push, a third-party site) is a blocked scenario,
  with `blocked_reason` `Needs human verification: <what to check>`; keep a runnable scenario for the
  in-app trigger. An email outcome is checkable: the steps cause the email and a check reads it.

## Boundaries and branches

Take them from the design decisions, Core behaviors, and in-scope test spec rows, never from Figma
Gherkin alone, and never invent or round a threshold.

- **Every numeric or time threshold gets a pair**: one scenario just inside and one just outside (29 and
  31 days for a 30-day rule). Describe the aged or expired state in plain English in `data`. "No
  fast-forward" is a live-clock limit, not a seeding limit: never skip a pair for it, and never check a
  seeding schema before planning one.
- **Every multi-outcome branch gets one scenario per outcome** (accept and reject, before and after the
  deadline).

Category them `boundary` and `branch`. They are never left out for size.

## Output

Write `test_plan.json` as the Plan skill says, with these differences:

- `subject` is the research's `subject`, and there is no `pr_number`. `app` is the research's first
  `apps` entry, and a scenario on another project's app sets its own `app`, so a multi-project feature
  is planned for each project.
- **Priority**: a feature run has no merge gate, so no scenario is `P0`. `P1` is for core flows,
  destination scenarios, directly changed copy, and the `boundary` and `branch` scenarios; `P2` for
  evidence-backed regression, viewport, permission, and spec coverage; `P3` for generic edge cases and
  speculative exploration. This replaces the Plan skill's `P0` rule.
- `discrepancies` records every research discrepancy except `code_only` ones (those are scenarios, with
  no source claim to contradict) as `{claim, code_does, consequence}`. A `likely_bug` row is never one.
- Credentials are Seed's concern, as for every plan: the first `data` entry names the account, and
  `data_requirements` do not exist.
- `generation_duration_seconds` is not stamped (the writer script times it from a PR's context file), so
  Report omits it.

## Native bundles

The run executes web only. For each `clients` entry of `research.json` with `researched: true` and a
`client` of `ios` or `android`, generate a bundle from that client's `###` subsection of Per-client
research, the shared journeys, Core behaviors, Settings involved, and its `notes_file`. Nothing in the
bundle is executed here.

- Plan from this client only. Put other clients' items in `feature_analysis.excluded` with reason
  `other_client`. Do not plan from Open questions, and exclude an `UNVERIFIED` item with reason
  `unverified`. Size as above, per client.
- Set `min_app_version` from the version gate. When the version table shows different content by build,
  write one test per content version the gate allows, or set `app_version_note` on a single test.
- Put each arm override in `settings[]` as `{name, value, override_method}`. Use visible text and test
  hooks from the research, never invented identifiers, and never web text, layout, or timing. Set
  `entry_point` to the deep link or the UI path.
- Localization: only from the client subsection's Locales and language setup, never web's line. Plan one
  test that switches to a listed locale when it lists at least one evidence-backed non-default locale and
  a Language setup, put the setup in `setup`, check the translated copy has no raw message id, and check
  the currency-formatted amount only when "Shows amount or country content" is yes. Otherwise exclude it
  with reason `unverified` and state the limitation in the summary.

Write `native/<client>/testCases.json` with `metadata` (`client`, `generated_at`, `total_test_cases`,
`source_type: "feature_research"`, `feature_analysis`) and `test_cases[]` rows `{test_id, details_file,
client}`; `native/<client>/test-NNN/details.json` per test with `client`, `test_id`, `test_name`,
`description`, `priority` (`P1` to `P3`), `device_class`, `min_app_version`, `user_state`, `settings`,
`entry_point`, `setup`, `steps` (each `{action, target, expected}`), and `teardown`; and
`native/<client>/test-cases-summary.txt` with an "Excluded from this run" section. Then write
`feature-test-manifest.json` in `PLAN_DIR`:

```json
{
  "schema_version": "1",
  "source_type": "feature_research",
  "feature_name": "<run.json.feature.feature_name>",
  "generated_at": "<UTC timestamp>",
  "clients": {
    "web": {
      "client": "web",
      "researched": true,
      "test_cases_file": "test_plan.json",
      "total_test_cases": 12
    },
    "ios": {
      "client": "ios",
      "researched": true,
      "test_cases_file": "native/ios/testCases.json",
      "test_cases_summary_file": "native/ios/test-cases-summary.txt",
      "total_test_cases": 6
    }
  },
  "skipped_clients": [{ "client": "android", "reason": "researched is false" }]
}
```

A client you did not generate has no `clients` entry: put it in `skipped_clients`. The web executor
reads `test_plan.json` only; a native runner reads the manifest, then loads its client's path.

## Upload

Upload what the Plan skill does, and the bundles:

```bash
python3 "$H" upload "<resources_prefix>" plan/feature-test-manifest.json "$PLAN_DIR/feature-test-manifest.json"
python3 "$H" upload "<resources_prefix>" plan/native "$PLAN_DIR/native"
```

Skip the second command when no native bundle was generated. Return the URIs in `artifacts`, with
`plan_uri`. A feature plan with no web scenario left returns `skipped` and uploads nothing, even when a
native bundle exists: the run has nothing to execute.
