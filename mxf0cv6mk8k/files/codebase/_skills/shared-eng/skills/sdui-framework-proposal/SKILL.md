---
name: sdui-framework-proposal
description: >
  Create or review an SDUI framework proposal: verify PRD, Figma, and proto/factory/client
  contracts, choose reuse, variant, extension, or new type, and draft against the live template.
metadata:
  product_area: SDUI
  id: c46ef281-39d5-4f8e-a975-be0273c5de66
  version: 1
---

# SDUI framework proposal

Produce an evidence-backed proposal that names the smallest correct change to the SDUI protocol.
Product requirements, readable designs, current source code, and the active template are separate
evidence sources; never blend an assumption into a fact.

## Live references

The detailed checklists live in Notion so one edit updates every consumer. Fetch each page with the
Notion MCP at the step that names it; `collection://` URIs are passed to the same fetch tool as the
`id`. Fetch a conditional reference only when its trigger holds. If a page a step needs cannot be
fetched, report `Blocked on references`, name the page, keep any completed analysis in chat, and
stop; do not work from memory of these pages.

### Always

| Reference                                                                                                                | Use at                           |
| ------------------------------------------------------------------------------------------------------------------------ | -------------------------------- |
| [Intake, evidence, and readiness states](https://app.notion.com/p/4f336e4950c64d4da8439349c478e400)                      | Step 1                           |
| [Candidate contract investigation](https://app.notion.com/p/6fdbbd0e6cc140b9aeb6ccdf822757fd)                            | Steps 3–5                        |
| [Template drafting and readiness validation](https://app.notion.com/p/3b35e7b992b64e29acb9e4d9d2f9f576)                  | Steps 6–7                        |
| [Proposal blocks by change class](https://app.notion.com/p/3e32efb5c25a81cc81d2fb50c287e006)                             | Step 6, choosing nested sections |
| [SDUI field contract rules](https://app.notion.com/p/3df2efb5c25a81c2ba94e31bfc9bb3be)                                   | Step 6, Proto definition         |
| SDUI Framework Proposals database (`collection://02108a6f-58fe-4258-b0f9-0497524e59de`), which holds the active template | Step 6                           |

### Conditional

| Reference                                                                                                                                                                     | Fetch only when                                                                              |
| ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------- |
| [SDUI experiment setup patterns](https://app.notion.com/p/3df2efb5c25a812b9ea1f5a77ab24474)                                                                                   | The change ships behind a setting or experiment                                              |
| [How to: Product Tile Logging](https://app.notion.com/p/2cd2efb5c25a807fbea4f6a6ae07c1b8), [How to: Brand Logging](https://app.notion.com/p/2fe2efb5c25a80e99f98c7c58f7ad72b) | The component or tile renders product or brand tiles                                         |
| [SDUI proposal reference map](https://app.notion.com/p/e7022fff97f84de59f7c17d830762cfc)                                                                                      | Step 2 when SDUI fit must be justified, or a step needs framework guidance not covered above |
| SDUI proposal skill reference registry (`collection://469cad77-c36b-4a4a-9648-a70ecc25f070`)                                                                                  | Two sources conflict and authority must be resolved                                          |

Evidence hierarchy: current source code > active template and normative framework pages >
component inventories and ownership metadata > design specs > prior proposals. Documentation
discovers and interprets; only code verifies a contract.

## Inputs

Discover before asking: PRD or feature spec; Figma nodes, screenshots, or redlines for the
desktop, tablet, and mobile viewports of every required platform; target surface, container, and
required platforms; target proposal page or the proposals database; any source
exclusions (for example "ignore the existing proposal"). Ask only blocking questions: those whose
answer would change the change class, eliminate every shortlisted candidate, alter the wire
contract, or supply design evidence a field depends on (the intake page lists them). An unread
required viewport is blocking until either the designer confirms which read viewport it reuses or
the user supplies an explicit assumption; record the confirmation or assumption as
`User-validated` in `Designs`, otherwise stay `Blocked on design access`. Honor exclusions even
when the excluded page surfaces in search.

Repositories: `Faire/backend` for protos and factories, plus `frontend`, `android`, and `ios` for
each target platform. Use the default branch unless the user names a PR or branch.

## Readiness states

Report exactly one state in every response and never draft a proto before `Analysis ready`.

| State                              | Meaning                                                                 |
| ---------------------------------- | ----------------------------------------------------------------------- |
| `Discovery incomplete`             | A blocking product or design requirement is unknown                     |
| `Blocked on design access`         | The design cannot be read and visual facts affect the contract          |
| `Blocked on contract verification` | A relevant proto, factory, or renderer cannot be inspected              |
| `Blocked on references`            | A live Notion reference or the proposal template cannot be fetched      |
| `Analysis ready`                   | Blocking requirements and every serious candidate contract are verified |
| `Proposal ready`                   | Template completed and the validation checklist passes                  |

## Workflow

### 1. Establish evidence

Fetch **Intake, evidence, and readiness states**. Keep an evidence ledger of each material claim
with source type, link, and status (`Verified`, `User-validated`, `Proposed`, `Conflicting`,
`Unknown`). If the request is a non-visual change (protocol or behaviour only, no design exists
by nature), record "No visual changes" plus how the behaviour is observed and skip the Figma steps.
Otherwise read each Figma node with the Figma MCP (`get_design_context` with
`disableCodeConnect: true` so unmapped properties are returned, plus `get_screenshot`). Ask for the
carousel or component-set frame,
not a single card, and for the missing viewports when only one is supplied (tablet often reuses
desktop; have the designer confirm rather than assume). If a `/design/` node is unreadable, request
screenshots or a written spec and mark `Blocked on design access`. Never infer structure from a
file or node title.

### 2. Decide fit and change class

In-page content added to a region that is already SDUI needs no fit justification; record that
and move on. Justify SDUI, using the reference map's decision criteria, when the proposal creates a
new surface, touches a non-SDUI region, or is an overlay or flow rather than in-page content (where
Conductor modals or native UI are the usual mechanism). If SDUI does not fit, say so and stop.

Then classify the change:

| Class               | Examples                                                                                                                                                     | Effect on the workflow                                                                     |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------ |
| **Component-level** | New or changed section instance, component, tile, variant, field                                                                                             | Steps 3–5 as written                                                                       |
| **Framework-level** | New layout or section type, core element, action, container behaviour, or a protocol field that changes client behaviour across surfaces (may be non-visual) | Steps 3–5 apply to core types or the protocol instead; see _Framework-level changes_ below |

### 3. Shortlist candidates

Branch on the change class first. **Framework-level:** shortlist from
`protos/protos-backend-layout/src/main/proto/indigofair/sdui/core/` and
`.../indigofair/sdui/components/core/` (sections, layouts, core elements, actions, and envelope
messages such as `Component`, `Tile`, `Section`, `ViewLayout`, `FilterablePaginatedSection`), not
surface components, then skip to Step 4. **Component-level:** load `sdui-component-identifier` (in
`backend`) when available; otherwise search
`protos/protos-backend-layout/src/main/proto/indigofair/sdui/` by semantic entity and by visual
structure. List every plausible Core, Community, and contextual candidate with the reason it made
the shortlist. Visual similarity is not contract compatibility.

### 4. Verify contracts in stages

Fetch **Candidate contract investigation** and follow its three stages.

- **Backend elimination.** For each candidate, load `sdui-key-list` to enumerate the canonical
  proto contract, then inspect the enclosing oneof, component-set and owner annotations, the
  factory or builder and its truly required inputs, representative usages, and action/logging
  assumptions. Eliminate candidates whose semantics, required domain data, actions, or container
  assumptions conflict with the requirement.
- **Client verification.** For each surviving candidate and target platform, load
  `sdui-client-spec` with the key list from `sdui-key-list` and the SHA of the branch in use for
  that repo (default branch unless the user named one). Read its `Registered:` line first: `no` or
  `legacy-arm-only` means the platform lacks the type and is platform work, not missing fields.
  Then treat per-key coverage as ledger evidence: `yes` / `partial` count as support; `model only`
  (parsed, not rendered), `no`, `n/a`, and `not established` do not, and `not established` stays
  `Unknown`. Compare the specs inline in the compatibility matrix, keeping envelope keys
  (`Tile`/`Component` wrapper fields) as framework facts rather than candidate gaps and treating
  one client's `no` against another's `yes` as absence on that client. Do not run
  `sdui-drift-compare` during a proposal, since it publishes an artifact page (it belongs to
  post-launch audits). For non-target clients sharing the wire contract, verify compatibility and
  support status.
- **Matrix.** Fill the compatibility matrix from the reference page for every serious candidate,
  calling out both missing requirements and irrelevant inherited fields.

If `sdui-key-list` is unavailable or aborts without a list (it resolves only `Component` and
`Tile` registry arms, so framework-level types such as layouts, sections, and envelope fields
usually abort), skip `sdui-client-spec` too (it needs that key list) and inspect inline for all
three stages: read the candidate's `.proto` under
`protos/protos-backend-layout/src/main/proto/indigofair/sdui/`, its arm in `Component.componentType`
or `Tile.tileType`, its `SDUI*Factory` under `core/core-layout`, and in each platform repo the
view or renderer that consumes each field (a DTO or mapper alone proves parsing, not rendering),
recording coverage per field yourself; record anything unread as `Unknown` in the ledger. If
code cannot be inspected at all, mark `Blocked on contract verification`; never reconstruct a proto
or factory from Notion summaries or generated client types.

### 5. Choose the smallest correct change

Framework-level changes use the ladder in _Framework-level changes_ below, not this one.
Component-level: decide in this order and stop at the first that passes the reference page's
decision rules:
reuse unchanged (fields, semantics, actions, logging, platforms all match) → rendering-only variant
(same fields, every field still meaningful, only arrangement differs) → contract extension (one
compatible optional field, meaningful across all variants) → contract refactor (domain-specific
type hides a shared archetype; needs owner alignment and a migration plan) → new Community or
contextual type (semantics, data, actions, or lifecycle differ materially). Also decide
explicitly: section, component, or tile; Core, Community, or contextual; owner and lifecycle;
existing vs new action; existing vs new factory. A deprecated type or enum value does not pass
"reuse unchanged" even when it is the live precedent; treat the deprecation as an incompatibility
and evaluate its documented replacement on the ladder instead, proposing to implement the
replacement where it is unimplemented. Un-deprecating is a rare exception, allowed only when the
deprecated implementation matches the use case exactly and was retired for disuse rather than
replaced; say which condition holds, verify per client whether its rendering support still exists,
and list the platform work. Never recommend a deprecated value without a warning. Put unresolved
policy choices in `Open questions` rather than choosing a default.

**Framework-level changes.** Using the Step 3 core shortlist, inspect every client's framework
layer, not one renderer. The ladder is: configure the existing type via
style or enum → extend the core contract → new core type. Add to the mandatory decisions: SDUI-team
ownership; support on every client before any surface adopts it; how each client degrades when it
receives an unrecognised oneof arm (verify in code, do not assume); minimum app versions; migration
or coexistence for surfaces already using the old type; and which surface adopts it first. These
land in the `Client rendering rules` and `Adoption plan` blocks in Step 6. For a non-visual change
there is no design to read; the observable behaviour and how to verify it stand in for it. Align
with the SDUI team in `#sdui-proposals` before drafting the proto.

### 6. Draft against the live template

Fetch **Template drafting and readiness validation** and **Proposal blocks by change class**. Load
the target page, or the proposals database and its current default template, immediately before
drafting. Keep its top-level headings (`Designs`, `Background Context`, `Proposal`) and required
properties; under `Proposal`, include only the blocks the matrix lists for the change class, in
matrix order, and delete the template's other tagged blocks. Do not add top-level headings. Fill
the proto diff and, where the matrix includes that block, the backend factory signature only at
`Analysis ready`. Every field must trace to a verified or
user-validated requirement; keep spacing, positioning, and platform rendering out of the wire
contract. Reject candidates with concrete incompatibilities in `Alternative options`.

Make the proto block self-explanatory so all platforms implement it identically, per **SDUI field
contract rules**: one short trailing comment per field (`// required|optional; bounds or default;
owner`), and a collapsed `Platform alignment` toggle under the block only for what a comment cannot
hold: which fields are required (factory refuses, clients drop the tile), the rendering default for
`UNKNOWN` or unrecognised enum values, list min/max with backend truncation, who owns text
truncation, and backend token spacing vs client-owned internal layout.

Write `Background Context` as labelled bullet groups, one per category, with **Analytics** and
**Experiment rollout** as separate groups. **Analytics** always names impression and click events
and their identifiers. **Experiment rollout** always states whether the change ships behind a
setting, even when the answer is no.

The additions below are conditional. For the two `Background Context` groups, when a trigger does
not hold keep the group and add one line saying the addition does not apply (for example, after
the events: "No product or brand tiles, so no new container"; or "Ships with the release, no
setting"). For `Proposal` blocks, the change-class matrix decides: include the block or delete it.

| Trigger                                                                                                                                                                                                | Then                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| The component or tile renders **product or brand tiles**                                                                                                                                               | In **Analytics**, name the new `ProductSurfaceContainer` or `BrandTileSurfaceContainer`, note that the backend sends it via `ComponentLoggingSpec.componentContainerData` (never hardcoded on a client), and route implementation to `create-event-logging`, `enable-tile-tracking-frontend`, `android-tile-tracking`, `enable-product-tile-tracking` / `enable-brand-tile-tracking`.                                                                                                                                                                                                                                                                                                                                                                                                                               |
| The change ships behind a **setting or experiment**                                                                                                                                                    | In **Experiment rollout**, pick a pattern from **SDUI experiment setup patterns** and state the setting, eligibility, and assignment carrier. A conditionally rendered new component assigns on `onView`; control returns an invisible `SpacerComponent` with the same `AssignSettingAction` and `componentName`. Never return nothing for control.                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| **Component-level** change that meets any one of: (a) introduces a new component or tile, (b) places an existing one on a surface it is not on today, (c) changes what a recommender or producer emits | Nest **Recommender integration** under `Proposal`. First follow the pattern the endpoint already uses: a `ComponentRecommender` surface gets a recommender (the preferred pattern for greenfield surfaces too); a producer-graph surface gets a new `@Produces` producer and its composition point. For a recommender, choose `OnlineComponentRecommender` unless a named per-request cost justifies `IdentifierBased`/`Global`. Then: new vs modified; if the existing one is a legacy `LayoutElementRecommender`, a separate prerequisite migration step (`migrate-recommender`); a best-guess data source marked `Proposed` unless verified; the `RecommenderSource`/`getPageTemplate()` slot and position; any legacy `LayoutElement` dual path. `create-sdui-recommender` owns the detail, so stay high level. |
| **Framework-level** change                                                                                                                                                                             | Nest `Client rendering rules` and `Adoption plan` (defined on the blocks page) instead of `Recommender integration`; include `Backend SDUI Factory` only if a factory or builder changes; give each alternative pros/cons.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |

End `Proposal` with a nested **Implementation plan**: one row per PR-sized step, in dependency
order, with columns `step key | repo | atomic outcome | skills | blockers | code anchors | visual
fixture`. `step key` is a stable id (`be-proto`, `web-renderer`) that `blockers` reference;
`atomic outcome` is one mergeable deliverable including its tests (never a separate testing row;
visual, unit, and integration tests ship in the PR that changes the code they cover); `code anchors`
are the files to start from;
`visual fixture` names the mocked payload and Figma node a client visual test renders (`n/a` for
backend rows). When the plan has client rows with a visual fixture, follow it with **Visual
verification**. It is a checklist the plan rows cite, not a row itself; nothing in it becomes a
Linear issue unless a row's `atomic outcome` names it. Two parts:

- **Component visual tests** (each client renderer row cites them; web = Storybook story +
  Chromatic snapshot, Android = screenshot test, iOS = snapshot test): states of the component
  itself rendered from the mocked payload, independent of the surrounding section. One case per
  applicable `Platform alignment` row, not a cross product: an optional field absent, an `UNKNOWN`
  enum default, the list at min and at max, the longest text, a missing image. Typically four to
  eight cases per client.
- **Layout and viewport checks** (manual, not automated tests): how the component sits in its
  section or layout per viewport, tiles per slide, column placement, spacing against neighbours.
  Attach "visualize with `sdui-component-visualizer` on web and an emulator" to the first row that
  yields a payload a client can already render (the recommender or producer row; the factory row
  for reuse; for a new type, the first client renderer row once it lands), and list the viewport ×
  placement combinations to eyeball.

Non-visual changes have neither; their rows name the observable check instead. Close with one line telling the author to invoke `create-sdui-linear-project` once the
proposal is `Proposal ready` and approved (pending shared-eng #1402; if it is not installed, say so
and hand off to the implementation skills directly).

### 7. Validate

Run the checklist on the drafting page. Every claim must trace to the ledger, every serious
candidate to source, and every field to a requirement. Confirm target clients, wire compatibility,
analytics, accessibility, fallback, ownership, and rollout are covered where material. Do not
report `Proposal ready` while any `Proposed` or `Unknown` ledger row or open question is
task-shaping, meaning its answer would add or remove an implementation-plan row or change a row's
repo, outcome, or blockers; copy, tokens, and metric names may stay open.

## Workspace writes

Draft in chat unless asked to create or edit a proposal page. Reload a supplied page before
editing and preserve its template. Never publish for review or change review statuses without
explicit approval.

## After approval

Once the page is `Proposal ready` and approved, invoke `create-sdui-linear-project` to turn the
implementation plan into a dependency-linked Linear project, one issue per row across backend, web,
Android, and iOS; the issues then hand off to the implementation skills below. Prompt the author to share the proposal in `#sdui-proposals`.

## Related skills

| Skill                                                                                                                  | Repo                   | Role here                                                       |
| ---------------------------------------------------------------------------------------------------------------------- | ---------------------- | --------------------------------------------------------------- |
| `sdui-component-identifier`                                                                                            | backend                | Step 3, candidate discovery                                     |
| `sdui-key-list`, `sdui-client-spec`                                                                                    | shared-eng             | Step 4, contract and renderer verification                      |
| `sdui-drift-compare`                                                                                                   | shared-eng             | Post-launch contract audit only (publishes an artifact page)    |
| `sdui-component-definition`                                                                                            | backend                | Proto                                                           |
| `sdui-component-factory`, `sdui-component-visualizer`, `sdui-payloads-from-existing-usages`                            | backend                | Factory, previews of existing types, payloads for shipped types |
| `create-sdui-recommender`, `migrate-recommender`                                                                       | backend                | New recommender, legacy migration                               |
| `sdui-component-changes-frontend`, `sdui-component-changes-android`, `sdui-component-changes-ios`                      | frontend, android, ios | Client renderers                                                |
| `create-event-logging`                                                                                                 | backend                | Tile container definitions                                      |
| `enable-tile-tracking-frontend`, `android-tile-tracking`, `enable-product-tile-tracking`, `enable-brand-tile-tracking` | frontend, android, ios | Client tile logging                                             |
| `create-sdui-linear-project` (pending #1402)                                                                           | shared-eng             | Approved proposal to Linear project                             |
