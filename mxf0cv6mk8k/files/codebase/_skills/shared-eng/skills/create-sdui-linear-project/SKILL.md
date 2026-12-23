---
name: create-sdui-linear-project
description: >-
  Turn an approved SDUI Notion proposal into Linear issues, one repository
  and one pull request each. Draft proposals get a dry run only.
compatibility: >-
  Requires read access to Notion and the relevant Faire repositories, plus a
  Linear MCP that can list and save teams, projects, and issues.
metadata:
  product_area: SDUI
  id: 09114a48-59d2-4850-95fc-834e179b184a
  version: 1
---

# Create an SDUI Linear project

Convert one SDUI proposal into a durable implementation plan that independent
coding agents can execute directly from Linear. Linear stores the plan; do not
create a parallel local task document.

## Guarantees

- One Linear issue produces exactly one pull request in exactly one repository.
- Every issue owns one independently reviewable outcome, including its tests
  and visual evidence.
- Every issue contains enough locked context and code starting points to begin
  work without this conversation.
- Agents may fetch linked evidence and inspect code, but must not reopen product
  decisions or absorb adjacent issues.
- Planning, approval, audits, and rollout review are gates, not implementation
  issues, because they do not produce code PRs.
- This skill writes Linear entities only. It does not edit code, create
  branches, open PRs, accept visual baselines, or subscribe to updates.

## Step 1: Read the proposal and enforce readiness

Required input: a Notion proposal URL.

Fetch the page. The template has three top-level headings: `Designs`,
`Background Context`, and `Proposal`. Read the change class from the
`Proposal` body. Blocks nested under `Proposal` follow the change-class
matrix; an omitted block is absent, not an empty section.

Read these when present:

- Designs, including a "No visual changes" statement
- Background Context groups: Analytics, Experiment rollout, and, on a
  framework-level change, Constraints
- Proto definition and its Platform alignment toggle
- Backend SDUI Factory
- Client rendering rules and Adoption plan
- Recommender integration
- Open questions
- Alternative options
- Implementation plan
- Visual coverage, nested after that table

The Implementation plan table has a `skills` column that lists the required
skills per row.

Extract the page's readiness callout and review-status property. Linear writes
require both:

1. readiness is `Proposal ready`; and
2. the proposal is approved, or the user explicitly confirms approval in the
   current conversation.

Every question that changes a PR boundary, wire contract, implementation,
acceptance criterion, platform scope, or dependency must also be resolved.
Examples: reuse vs new type, client support, responsive behavior, minimum item
count, source producer, setting contract, target platforms, and rollout order.

When clients render visual behavior, readiness requires the `Visual coverage`
checklist. Each named combination is a case. A complete `Platform alignment`
toggle may supply the rules that checklist is derived from. Every in-scope
client uses that same checklist. When `Designs` says "No visual changes",
there is no visual checklist; the plan rows name the observable check instead.

`Discovery incomplete`, `Blocked on design access`, `Blocked on contract
verification`, `Blocked on references`, `Analysis ready`, `Not Ready`,
`Draft`, `Proposed`, `Unknown`, and task-shaping open questions are not
implementation-ready. In that state:

- produce the normalized brief and provisional issue graph;
- list the exact decisions preventing direct execution;
- do not create a Linear project or issues.

Do not create investigation-only tickets to compensate for an unfinished
proposal. Resolve implementation-shaping research in the proposal workflow,
then rerun this skill.

## Step 2: Normalize locked implementation context

Build this brief from verified or user-approved facts:

```markdown
## SDUI implementation brief

- Outcome: <user-visible result>
- Change class: <component-level | framework-level>
- SDUI decision: <reuse | variant | extend | refactor | create new>
- Type: <section | component | tile>; <Core | Community | contextual>
- Proto: <message, oneof arm, changed fields/enums, compatibility>
- Backend construction: <factory/builder and canonical payload>
- Delivery: <recommender | producer graph | adoption plan | existing producer>; <surface/slot>
- Platforms: <web, Android, iOS subset>; <verified support gaps>
- Shared UI: <Community/Slate/CommunityUI work or none>
- Behavior: <content, actions, analytics, accessibility, empty/error states>
- Responsive: <verified viewport behavior>
- Visual contract: <Notion heading/block URL, approval timestamp, case IDs>
- Experiment: <setting, eligibility, assignment carrier, control behavior>
- Rollout: <merge/deploy order and gates>
- Sources: <Notion, exact Figma frames, relevant PRs>
```

Keep evidence status visible. If a field cannot be filled from the approved
proposal or a user-confirmed fact, write `BLOCKER: <field> not resolved` in
that slot and surface it in the Step 5 preview. Do not invent the value. A
`Proposed` or `Unknown` detail that an issue would have to decide is a
readiness blocker, not permission for the agent to choose.

At `Proposal ready`, the Implementation plan is the starting issue list: one
row, one issue, except a tests-only row, which is folded onto its owning code
row and does not become an issue. Columns are `step key | repo | atomic outcome
| skills | blockers | code anchors | visual fixture`. Keep each `step key` as
the Linear task key, and use the `blockers` column for `blockedBy`.

Before writing Linear, do a validation pass over the table: confirm each row
is a single repository, a single atomic outcome, and has the right blockers;
fill any missing code anchors from current source; and split or add rows that
the proposal forgot. A missing table is a readiness blocker. Do not add a new
row the table does not contain, and do not split a row into new step keys. A
row that joins independent deliverables is a readiness blocker; the proposal
adds those rows. Missing visual-test cases for an existing platform view row
are added inside that row's issue, not as a new row. Verify every row against
current code before writing Linear.

## Step 3: Ground every proposed PR in current code

Before drafting Linear descriptions, inspect the default branch of each
affected repository unless the proposal pins a branch or PR.

For every proposed issue, resolve:

- exact repository, package/module, file paths, and symbols to change;
- nearest implementation pattern and nearest relevant tests;
- whether the named implementation skill exists in that repository;
- whether the work is actually needed on that platform;
- generated proto/API refresh path;
- focused validation entry points;
- the upstream PR or artifact that establishes its inputs.

Source code verifies contracts; the proposal explains intent. If code
contradicts the approved proposal, stop and report the conflict rather than
encoding stale context into Linear.

Omit no-op platform issues. If client support is unknown, the proposal is not
ready. `Visual coverage` combinations are the named cases. When one of those
combinations has no visual test on a platform that implements it, add that
test in that platform's view issue. If the block says that platform omits the
case, mark it `N/A` and do not add the test. When `Designs` says "No visual
changes", do not add visual tests. Do not open a separate visual-test issue.

### Build the cross-client visual contract

Before atomizing client work, copy `Visual coverage` into one case matrix.
Slugify each named combination into a stable case ID. Include only those
combinations.

```markdown
| Case ID     | Canonical payload delta         | Shared expected behavior         | Viewports | Approved platform exceptions  |
| ----------- | ------------------------------- | -------------------------------- | --------- | ----------------------------- |
| <stable-id> | <fields present/absent/changed> | <render, fallback, omit, action> | <sizes>   | <none or explicit difference> |
```

Use this list only to notice gaps in that block. A rendered behavior the
Notion block does not name is a readiness blocker. Do not invent that case ID
or add it in Linear. These are the usual cases to consider; only add visual
tests for the combinations the proposal says are realistic and meaningful:

- default/minimal and maximal content;
- minimum/maximum list bounds and empty results;
- each required field missing, with the agreed drop/fail-closed behavior;
- each meaningful optional-field fallback;
- long, multiline, localized, and segmented text;
- image absent/error and deterministic image handling;
- action present/absent, CTA gating, and whole-tile interaction;
- `UNKNOWN`, unrecognized, or omitted enum values;
- loading/enrichment/error states;
- mobile, tablet, desktop, and accessibility behavior.

Missing-field and fail-closed behavior are normally owned by the logic layer
(DataMapper, ViewState builder, or business logic) and do not need a view-only
visual test unless the proposal says the view itself decides the fallback.

Produce canonical JSON once, then paste that same JSON onto each view issue
and each logic issue. Wiring, surface, and shared-view issues do not receive
it. Clients do not generate their own payloads.

- A new or changed factory attaches the suite inside the `backend-factory` PR.
  After the `backend-proto` PR merges, generate the canonical JSON from that
  proto, validate it with `sdui-component-visualizer`, and merge the factory PR.
  After that PR merges, paste that JSON onto each blocked view and logic issue.
- An existing type with no factory change uses `sdui-payloads-from-existing-usages` once. If the proto is already on the default branch, run it now and include the suite in the view and logic issues. If a `backend-proto` issue still has to land, record the paste responsibility in that issue's Handoff section: after merge, run `sdui-payloads-from-existing-usages` once and paste the suite onto each view and logic issue.
- A Notion-named case is covered only when the JSON instantiates the field state that case names, including absent, empty, or UNKNOWN. A payload for the same component is not enough.
- When an observed payload is the right component but lacks that field state, derive the case once from it, using only the delta the Notion block names, and paste that same JSON to every view and logic issue. Clients do not derive their own deltas.
- A component-level case with no observed payload of that component, and no delta to derive, needs a factory row in the Implementation plan. If that row exists, it owns the suite and view and logic stay blocked until it pastes. If the plan has no factory row, that is a readiness blocker. Do not create the row here, and do not hand-write JSON from scratch. This does not apply to a framework layout or section row whose visual fixture already names a `ViewLayout`, or to a non-visual row. A behavior the Notion block does not name stays a readiness blocker.
- Do not paste a partial suite. A view or logic issue receives JSON only from the owner named above, and only after that owner has instantiated or derived every Notion-named case. When a factory issue exists, it is that owner even if the proto is already on the default branch.

A factory the proposal already requires has no JSON until that PR merges;
leave view and logic blocked until the paste. Visual tests render the full
pasted JSON for each case, including absent, empty, and UNKNOWN fields. A plan
row with visual fixture `n/a` does not receive that JSON or a visual suite;
use the observable check named on the row. A framework layout or section row
uses the mocked `ViewLayout` payload named in its visual fixture.
Record the Notion block URL and page last-edited timestamp with the matrix.

Every in-scope `<platform>-view` issue references that same block, lists the
same case IDs, and implements each case in its visual tests. Mark a case
`N/A` only when the Notion block says that platform omits it. A different
approved rendering is still implemented on that view issue. Harness details
may differ; rendered behavior may not, except for that approved difference.

Before Linear writes, compare the generated client descriptions and stop if
their expected outcomes drift. An approved `N/A` is not drift: that platform
lists the case as omitted and the others implement it. A different outcome for
a case two platforms both implement is drift. Report the drifting case IDs and
conflicting expected outcomes, treat the conflict as a readiness blocker, and
do not create the Linear project until the proposal resolves the drift.

## Step 4: Atomize the PR graph

Classify each Implementation plan row with this table. Keep a row the table
does not name, using the plan's step key, repo, skills, and blockers. A
tests-only row is the exception: do not create an issue for it. Do not
split a row into new step keys. A row that joins independent deliverables is
a readiness blocker; the proposal adds those rows. A tests-only row is not an
issue. Fold its outcome and skills only when `blockers` names exactly one
code row that owns that behavior: the view row for a visual suite, otherwise
the code row whose behavior the tests cover. Copy the visual fixture only
when it is not `n/a` and that owner is a view row. Every other `blockers`
value is a readiness blocker, including empty, several rows, or one row that
cannot own those tests. Do not drop the tests.

Component-level client rows use the view, logic, and wiring outcomes below
only when the plan already has those rows. Framework-level client rows stay
one issue per plan row and use the framework layer named in Client rendering
rules. Do not create a factory, recommender, or shared-view issue the plan
omits. If rendering needs a new design-system component and no row covers it,
that is a readiness blocker.

| Key                        | Atomic PR outcome                                                 | Primary routing                                                                                                   |
| -------------------------- | ----------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------- |
| `backend-proto`            | Proto/enum/registration contract only                             | `sdui-component-definition`                                                                                       |
| `backend-factory`          | Factory/builder plus focused tests and its canonical mock payload | `sdui-component-factory`; validate with `sdui-component-visualizer`                                               |
| `backend-legacy-migration` | Migrate one legacy recommender before adoption                    | `migrate-recommender`                                                                                             |
| `backend-recommender`      | Add or change one `ComponentRecommender` and surface wiring       | `create-sdui-recommender`; validate with `sdui-component-visualizer`                                              |
| `backend-producer`         | Add or change one producer-graph delivery path                    | `producers` plus the nearest surface producer; validate with `sdui-component-visualizer`                          |
| `backend-logging`          | Add one backend analytics/container contract                      | `create-event-logging`                                                                                            |
| `<platform>-shared-view`   | Add the platform-agnostic visual component                        | `design-system-frontend`, `design-system-android`, or `design-system-ios`, plus that platform's visual-test skill |
| `<platform>-view`          | Renderer and core view, plus visual tests for the shared cases    | `sdui-component-changes-<platform>` plus the platform visual-test skill                                           |
| `<platform>-logic`         | Map the canonical payload into that view                          | `sdui-component-changes-<platform>`                                                                               |
| `<platform>-wiring`        | Register the component so a surface can host it                   | Android plugin and module; iOS registrar; web render map                                                          |
| `<platform>-surface`       | Fetch/host a ViewLayout on one client surface                     | Android `sdui-viewlayout-integration`; iOS `sdui-surface`; web has no SDUI surface skill                          |
| `framework-<platform>`     | Implement one core framework contract on one client               | proposal-named framework skill or verified framework entry point                                                  |
| `framework-adoption`       | Adopt the supported framework change on the first backend surface | proposal-named backend delivery skill                                                                             |

Reject a plan row that breaks one of these. Do not repair it by adding issues:

- Never combine proto, factory, and delivery work.
- `<platform>-shared-view` screenshots the design-system component with that
  platform's visual-test skill. It does not use the SDUI payload or case
  matrix. On web, add `slate-create-component` when this PR creates a Slate
  component. Never combine that view with SDUI wiring.
- Never combine component internals with ViewLayout screen integration.
- Never combine repositories or platforms.
- Keep a legacy recommender migration separate from the new adoption.
- On each client, `<platform>-view` comes first and includes its visual
  tests, so the view is validated before later work. Do not split those tests
  into their own PR.
- `<platform>-logic` is the mapper, ViewState builder, and ChildViewModel.
  Web has no separate mapper. A logic row exists only when the plan already
  separates non-visual behavior, such as actions or eligibility. Do not add
  that row here.
- `<platform>-wiring` is registration only: Android plugin and module, iOS
  registrar, or the web render map. Screen fetch and host stay on
  `<platform>-surface`.
- Never combine the view, the logic, and the wiring.
- A new setting stays in the delivery issue unless the proposal already splits
  it into its own code PR.
- Client analytics stay in the logic issue unless the proposal names a
  separate logging skill and a separate PR. When there is no logic issue,
  they stay in the view issue.
- A web surface issue names the verified fetch/host path and general
  data-fetching guidance. Do not invent a web SDUI surface skill.
- If an outcome needs "and" to join independent deliverables, stop. The
  proposal must split that row.

Use the proposal's actual delivery architecture. Producer-graph surfaces use
`producers`, not `create-sdui-recommender`. Existing recommenders being migrated
use `migrate-recommender` first.

Each skill name is the `name` of a skill in the repository that owns the
issue. Reference it by name in the issue's Required Skills section. Do not
look up shared-eng plugin paths; use the skill name as it appears in that
repository.

Dependencies, recorded with `blockedBy` and each issue's Sequence section:

- A serialized contract change lands and deploys before code emits it. Do not
  stack across repositories.
- Backend order, when those issues exist: `backend-proto`, then
  `backend-factory`, then later backend issues that emit the contract.
- Client order, when the plan rows exist: `<platform>-shared-view`, then
  `<platform>-view`, then `<platform>-logic`, then `<platform>-wiring`, then
  `<platform>-surface`. Shared-view is not the payload source.
- `<platform>-view` is blocked by that shared-view issue when it exists and
  by the payload source. It also stays blocked until the canonical JSON is
  posted on it.
- `<platform>-logic` is blocked by `<platform>-view` and stays blocked until
  the canonical JSON is posted on the logic issue. `<platform>-wiring`
  follows logic, or the view issue when logic is omitted.
- A developer may stack the same-repository issues in that order, one PR per
  issue, instead of waiting for each to merge. Merge the stack in that order.
  Do not combine their outcomes into one PR. View and logic still wait for
  the canonical JSON before their stack starts.
- A net-new type's backend delivery waits for every in-scope wiring issue.
  Existing supported types may deliver after the factory.
- Client surface integration waits for that platform's wiring and backend
  delivery.
- Framework adoption waits for every required client framework implementation.
- A new enum value lands separately before any writer persists or emits it.
- These component orders apply when the plan rows were split that way.
  Framework-level rows follow the Implementation plan's `blockers` column.
  Adoption waits for every client row that column names.

Do not represent dependencies with parent/subtask relationships. Use
`blockedBy` between peer PR issues.

## Step 5: Preview the plan

Before any Linear write, present:

- proposed project name: the Notion proposal title, unless the user named one;
- Linear team: the exact team the user named — if unnamed, list teams and stop;
- normalized brief;
- cross-client visual case matrix and approved exceptions;
- ordered issues with repository, outcome, skills, and blockers;
- which same-repository issues may be stacked, and which cross-repository
  blockers must merge first;
- parallel work lanes;
- omitted platforms and why;
- exact assumptions or unresolved blockers.

Asking to plan, review, or split the work is not permission to write. Write
in this turn only when the user asked to create the Linear project, or
confirmed this preview, and the name and team are confirmed. If the brief
contains BLOCKER fields, list them in the preview and stop after the preview;
do not write Linear entities until the proposal resolves them. Otherwise stop
after the preview. If the user changes scope, rebuild the graph before writing.

## Step 6: Resolve or create the Linear project

Probe Linear by listing teams. If unavailable, stop; do not use raw HTTP.

Use the confirmed team ID. Search for an exact-name project:

- same name and same Notion source: reuse;
- same name with different/absent source: ask whether to reuse or rename;
- no match: create in `Backlog` or the equivalent planned state.

Project description:

```markdown
## Goal

<user-visible outcome>

## Locked contract

<SDUI decision, proto summary, delivery architecture, platforms>

## Source material

- Approved proposal: <Notion URL>
- Figma: <platform-labelled exact frame URLs>
- Visual contract: <Notion block URL and case IDs>

## Delivery rules

- One issue = one repository = one atomic PR.
- Follow `blockedBy` order. Same-repository issues may be stacked in that
  order. Cross-repository blockers merge first.
- View and logic issues also wait until the canonical JSON is pasted on
  them. Do not start that stack before the paste.
- Visual fixtures use production-shaped mocked backend payloads.
- Every client implements the same approved visual case IDs and behavior.
```

Do not assign issues or set labels unless explicitly requested. Label writes
replace the full set and may remove automation labels.

## Step 7: Write agent-executable issues

Create in topological order. Before creating, list project issues and reuse an
exact title or stable marker:

```html
<!-- sdui-project-task: <step key> -->
```

Do not overwrite human-edited reused issues. Report material drift and ask
before updating.

Read `references/issue-contract.md` and fill every section of its description
template. Into each view issue, copy the view-instructions subsection and
that platform's section, including every bullet under it. Do not copy the
other platforms. Into each logic issue, copy only the logic-issue paragraph.
Use literal Markdown newlines, not escaped `\n`.

## Step 8: Report

Return:

- Linear project URL;
- created/reused issues grouped by repository;
- dependency order and parallel lanes;
- cross-client visual case matrix and any approved exceptions;
- omitted tasks with evidence;
- first unblocked PR issue.

Do not begin implementation or subscribe to project/issue updates.
