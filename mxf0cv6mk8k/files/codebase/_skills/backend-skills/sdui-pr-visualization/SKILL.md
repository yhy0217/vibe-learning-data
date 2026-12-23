---
name: sdui-pr-visualization
description: >
  Writes ViewLayout preview links to the Samurai answer file when a backend PR changes
  how SDUI looks on clients, or ViewLayout JSON (no encoded links) when the PR adds a
  new Component.componentType arm. Runs when the sdui-pr-visualization label is applied
  to a backend PR, or when asked to visualize visual SDUI changes on a backend PR.
disable-model-invocation: true
metadata:
  id: 949e2591-274c-4511-8c27-8ea78d647f06
  version: 9
  product_area: SDUI
---

# SDUI PR visualization

Produce an informational preview when a backend PR will change how SDUI looks on clients.
This is not a defect review and not a Faire Review skill. Do not flag the change as
incorrect. Do not invent style or logic findings. Do not post inline review comments.

Samurai runs this skill from the `sdui-pr-visualization` githubTask when someone applies
the `sdui-pr-visualization` label to a backend PR, or when a user asks to preview visual
SDUI changes on a PR. The label is an explicit request for feedback, so every run produces
an answer — a preview when the diff is visual, otherwise a short note saying why not.

## Delivery

The task is an `ASK_SAMURAI` task. Its prompt names an answer file
(`.stored_answers/answer_<task>.md`). Write the complete PR comment markdown to that
file and stop; Samurai's next step reads the file and posts it as one top-level PR
comment. Do not post the comment yourself with `gh`, GitHub MCP tools, or
`submit_samurai_response` — that would double-post. Do not leave the answer file empty
or missing.

Delegate JSON generation, entry-point selection, adjacent surface context, and
preview-link encoding to the visualizer reference below, Path B in non-interactive mode. This skill owns:
checking out the labeled PR, visual-change detection, and the PR comment.

## Check out the labeled PR first

The working tree is not guaranteed to be the labeled PR. On a `gh stack` or
branch-chain stack, Samurai appends this task to the bottom-of-stack PR's request,
so the sandbox has the bottom branch checked out; the prompt then starts with
`For https://github.com/Faire/backend/pull/<N> (branch <ref>), …` naming the PR that
was actually labeled. A long-lived sandbox can also predate the latest push.

Before reading any file or diff:

1. Resolve the target PR: `<N>` from that `For …/pull/<N>` prefix when present,
   otherwise the PR number in the prompt.
2. `gh pr view <N> --repo Faire/backend --json headRefName,headRefOid`.
3. If `git rev-parse HEAD` is not `headRefOid`:
   `git fetch origin <headRefName> && git checkout <headRefOid>`.
4. Use this `headRefOid` as `<head_sha>` everywhere below (comment marker,
   same-SHA duplicate check) and diff against the PR's base
   (`gh pr diff <N> --repo Faire/backend`), not against whatever branch the
   sandbox started on.

If the checkout fails, write the no-preview note with that reason.

---

## No preview

Do **not** generate a preview when any of these is true. Instead write the
no-preview note (below) to the answer file:

- Every changed production file is test-only (`src/test/`, `src/integrationTest/`,
  `src/componentTest/`, `src/testFixtures/`).
- The diff only touches logging (`logging_data`, event names, metrics, traces).
- The diff only touches retrieval, ranking, eligibility, or setting gates without
  changing the component proto, factory fields, layout, spacing, copy, images,
  actions, tile chrome, or which component types are returned.
- The diff is a rename, import cleanup, comment, or equivalent payload-preserving
  refactor.
- You cannot produce a valid `ViewLayout` preview (missing factory, unreadable
  file, or JSON you cannot stand behind).
- The visualizer
  returns an error, cannot select an entry point, or does not complete.
- A real preview comment with the exact marker
  `<!-- sdui-preview sha: <head_sha> -->` already exists (the label was
  re-applied without a new commit). Use the `headRefOid` from Check out the
  labeled PR first. A `sdui-no-preview` marker is not a preview and must not
  block a later attempt for the same SHA.

The no-preview note is the whole answer file. Keep it to this shape — no links,
no JSON, no findings:

```markdown
<!-- sdui-no-preview sha: <head_sha> -->

## SDUI preview not generated

No preview generated for this commit: [one-line reason, e.g. "the diff only
changes logging data", "a preview for this commit is already posted above",
"the visualizer could not select an entry point for `FooLayoutCompiler.kt`"].
```

A new `Component.componentType` arm is never a no-preview case; see New
component types.

A helper proto or a new field on an existing `Component.componentType` member
**is** a visual change to a shipped type (including a new optional proto field
the factory now populates, e.g. `subtitle` on `HeaderComponent`). Produce
the app (Revyl) and web previews. Do not write the no-preview note. Do not take
the JSON-only path. Do not skip because the field is optional or because the
oneof arm is unchanged.

If you would not yourself inspect a preview (links or ViewLayout JSON) to
understand the PR, write the no-preview note — except for the helper-proto /
new-field cases above, which always warrant a preview. Skipping encoded links
because clients cannot render a new type is not a no-preview case.

---

## Visual-change gate

A preview is warranted when the production diff changes **client-rendered SDUI**:

- `convert()` / factory `build*` / `create*` now emits a different component type,
  field, layout, spacing, copy, image, action, or tile chrome.
- A Producer `@Produces` method changes the visual item shape, variant, order,
  count, grouping, or intermediate data consumed by an SDUI assembler.
- Components are added, removed, reordered, or wrapped differently.
- A `RecommenderSource` / page-template change moves a recommender relative to
  siblings (position is visual).
- An SDUI proto field that factories populate for clients is added, removed, or
  remapped.

When only some files are visual, preview those and ignore the rest.
If the production diff introduces a new component type (see New component
types), still generate ViewLayout JSON, but do not encode preview links.

Producer-based surfaces do not need a recommender or real recommendation data.
The visualizer traces the changed producer output to its downstream SDUI
assembler and fills the rendered branch with representative synthetic values.
If a producer change only alters retrieval/ranking while the rendered item
shape and composition stay unchanged, it remains a no-preview case.

---

## New component types

Still write a `## SDUI preview` comment. Do **not** write the no-preview note.

Newly added component types need client proto and renderer support before
the app previews or the staging web visualizer can render them. Still generate
ViewLayout JSON as usual. Do **not** encode app or web preview links
— shipped clients cannot render the new type. Skip links only; still write
the comment with the JSON.

A new type **requires** a new arm on the `Component.componentType` oneof
in `server_driven_layout_data.proto`. A new `*Component` message, a new
`.proto` under `indigofair/sdui/components/`, or a factory/producer that emits
that arm can name the type in the comment — they do not take this path by
themselves.

Do **not** treat as a new type: a helper or supporting proto (no new oneof
arm), new fields on an existing oneof member, a new factory for an
already-shipped type, or wrapping/reordering existing types.

Follow the visualizer's Path B as usual (including
adjacent surface context), with **JSON only — do not encode**. Read the resulting
`.scratchpad/sdui-viewlayout-preview.json`, or both
`.scratchpad/sdui-viewlayout-preview-web.json` and
`.scratchpad/sdui-viewlayout-preview-app.json` for a platform split. Do not
re-derive the JSON. Run
`.agents/skills/sdui-component-visualizer/tools/encode-payload.py <file> >/dev/null`
once per JSON file as a check (the PR checkout's protos include the new arm).
If it exits 1 with `is not a valid ViewLayout`, invoke the visualizer once more
with the printed error and the same inputs. If it still fails, keep the JSON and
put the error line in a `**Validation:**` line above the `<details>` block. Any
other non-zero exit (for example `uv` missing) is not a JSON problem: skip the
check and keep the JSON. Still apply Procedure step 0. Tell the invoker to add client
support for the new type, then test against that JSON. Use this shape:

````markdown
<!-- sdui-preview sha: <head_sha> -->

## SDUI preview

**FooComponent** is new in this PR. Add client proto and renderer support
for it, then test against this ViewLayout JSON (app / web
preview links are skipped because shipped clients cannot render it yet).

Preview docs: [SDUI Visualizer docs](https://www.notion.so/faire/SDUI-Visualizer-Tools-2552efb5c25a80f69d7fd6c009d64296)

<details>
<summary>ViewLayout JSON</summary>

```json
{...scratchpad ViewLayout...}
```

</details>
````

If web and app JSON were split, include both payloads in separate
`<details>` blocks (`ViewLayout JSON (web)` / `ViewLayout JSON (app)`).

---

## Procedure

### 0. Stop before generation when this SHA already has a preview

List existing top-level PR comments on the labeled PR (`<N>` from Check out
the labeled PR first) and apply the same-SHA rule in No preview: a real
`<!-- sdui-preview sha: <head_sha> -->` comment means write the no-preview note
and stop; a `sdui-no-preview` marker never blocks a new attempt.

If the production diff introduces a new component type, run step 1 with
JSON only (do not encode) and write the comment in New component types.

### 1. Generate the preview (delegate)

From the checked-out PR head, read
`.agents/skills/sdui-backend-authoring/references/visualize-component.md`.
For an older head without that file, read `.agents/skills/sdui-component-visualizer/SKILL.md`
instead. Use the first file that exists. Follow Path B in **non-interactive mode**
with adjacent inclusion (see Invocation modes and Path B) using only the visual
production file paths from the diff, for example:

```text
Path B, non-interactive, include adjacent. Files:
- layout/src/main/kotlin/.../FooHeaderSduiRecommender.kt
```

For a Producer-based surface, pass the changed producer/graph/fetcher as the
primary file. The visualizer owns the bounded downstream trace to the SDUI
assembler and synthetic sample generation; do not require a recommender, run
the graph, or fetch real recommendations.

For a new component type, add `JSON only — do not encode` to that
invocation. Do not paste app or web links from the visualizer.

Pass only files that passed the visual-change gate (not tests). The visualizer
owns entry-point selection, adjacent surface context, JSON, preview URLs, and
the adjacent-component callout. Do not re-derive that flow here. Do not ask it to
confirm, validate, or hand off to another skill. When web and app JSON differ
(product-grid immersion, `isMobileApp` branches), the visualizer writes two
payloads. For existing types, paste its Android, iOS, and web preview lines
as emitted (both apps use the app payload). For a new component type, do not
encode — include both JSON files in the comment instead.

If the diff touches components on multiple distinct surfaces (e.g. home feed
and brand page), follow Path B once per surface
with only that surface's files, rather than combining all changed files into a
single invocation. Classify each changed file's surface with
`references/surface-classification.md` (read it before classifying).

See No preview if the visualizer cannot finish.

### 2. Write the PR comment to the answer file

If a preview exists only for an earlier commit, write a **new** comment — do
not edit the old one.

The answer file becomes **one new** top-level PR comment (not inline review
findings). This is informational DX, not a required change. Never edit earlier
preview comments when a new commit is pushed — authors compare revisions by
reading the thread. Exception: if the PR has more than three existing comments
whose first line is a real-preview marker (`<!-- sdui-preview sha: … -->`), add
a note to the new comment: "Earlier previews in this thread reflect previous
commits." Comments marked `sdui-no-preview` do not count. Do not delete old
comments.

For a new component type, use the comment in New component types
instead of the preview-link shape below. Include the scratchpad JSON;
do not encode or paste preview links.

Use this shape:

```markdown
<!-- sdui-preview sha: <head_sha> -->

## SDUI preview

This PR changes how **[component, recommender, or producer output]** renders[ on **surface**].
Preview with representative sample data (not live traffic):

Preview docs: [SDUI Visualizer docs](https://www.notion.so/faire/SDUI-Visualizer-Tools-2552efb5c25a80f69d7fd6c009d64296)
Android preview: [Screenshot](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) · [Live session](https://app.revyl.ai/sessions/...) (Revyl sign-in; ends after 30 min idle)
iOS preview: [Screenshot](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) · [Live session](https://app.revyl.ai/sessions/...) (Revyl sign-in; ends after 30 min idle)
Web preview: [Web preview](https://www.staging.faire.dev/sdui-visualizer?payload_gzip=...) (no login needed)

![Android preview](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) ![iOS preview](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...)

This preview includes adjacent components that render next to the changed one on the client — they are surface context, not additional modified entry points:

- Changed: `[FooSduiRecommender or FooProducer]` (`HeaderComponent`) — [one-line visual delta]
- Adjacent: `[FooGridSduiRecommender or assembler sibling]` (`GridComponent`) — [source-group or assembler context]

**Assumptions**

- [sample data, omitted siblings, layout type]

[Earlier previews in this thread reflect previous commits.]

This is an informational preview, not a request to change the PR.
```

Rules:

- The answer file holds only the comment markdown above — no preamble, no
  explanation of what you did, nothing after the closing line.
- Put the current head SHA in the HTML marker on the first line so later runs
  can detect same-SHA duplicates. Never omit it and never use the
  `sdui-no-preview` marker for a real preview.
- Use the exact preview-link markdown produced by the visualizer in its
  final output block (the block with the Revyl and staging links), including
  its adjacent-component callout when siblings were included. Never truncate
  gzip URLs. After writing the answer file, run
  `bash .agents/skills/sdui-component-visualizer/tools/verify-preview-url.sh`
  once each on `.scratchpad/sdui-web-url.txt` (the web URL the visualizer
  saved), `.scratchpad/sdui-deeplink-android.txt`,
  `.scratchpad/sdui-deeplink-ios.txt`, and the answer file (one operand per
  invocation). If verify fails, run Path B
  again with the same inputs, rewrite the answer file from its new output
  block, and re-run every verify. If it fails again, write the no-preview note
  with reason "preview URL verification failed after retry". Skip this on the
  new-component-type path — include JSON instead.
- App previews need `REVYL_API_KEY`; this skill never runs `revyl auth login`.
  If the visualizer's Revyl pre-flight fails, write the no-preview note with
  reason "Revyl pre-flight failed: <first error line>" and stop.
- Name the visual delta in one line (e.g. "title now uses `titleElement` plus
  subtitle", "carousel added after the header").
- Omit the adjacent-component callout when the visualizer previewed only the
  primary component.
- Omit Surface when it is unknown.
- Do not attach the full ViewLayout JSON to the PR comment, except on
  the new-component-type path in New component types.

---

## Related skills

- [Visualize a component](../sdui-backend-authoring/references/visualize-component.md):
  Path B JSON, entry-point selection, adjacent recommenders, and preview URLs.
  Do not reimplement that flow here.
- [Create a recommender](../sdui-backend-authoring/references/create-recommender.md):
  `RecommenderSource` wiring and sibling spacing.
- **`7f3a1c9e-4d82-4a5f-b6e3-8c9d0e1f2a3b`** (`inspire-feed-review`): home-feed
  correctness review. Orthogonal; do not mix checklist violations into the
  preview comment.
- **`4b2db2fa-4c65-45e4-91da-5ba6f22ac29d`** (`producers`): Producer graph
  concepts. Visualizing a Producer surface reads graph/data flow but never
  executes the graph or uses live data.
