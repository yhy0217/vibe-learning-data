# Issue contract

Read this when writing each Linear issue. Copy the template and the matching
platform section into the issue. Fill every placeholder from the verified brief
and current code.

Put `[repo=Faire/<repo>]` on its own line immediately after the Goal
paragraph. The agent runtime uses that line to target the repository for
code operations. Replace `<repo>` with the GitHub repository name, such as
`backend`, `frontend`, `android`, or `ios`. Do not wrap the tag in a code fence
or move it.

## Description template

```markdown
### Goal

<one independently reviewable outcome>

[repo=Faire/<repo>]

### Why this PR exists

<role in the user outcome and why it is separate>

### Sequence

- Lane: <backend or platform>
- Order: <this step, and the earlier and later steps that exist in this lane>
- Blocked by: <every blocker: same-repository predecessor, payload-source issue, and any other cross-repository blocker>
- Unblocks: <next issue, or none>
- Set Linear `blockedBy` to every issue in Blocked by.
- Same-repository issues in this order may be stacked: branch this PR from the
  previous issue's branch instead of waiting for it to merge. Keep one PR per
  issue and merge the stack in this order. Do not absorb the previous outcome.
- Do not stack onto another repository. Wait until each cross-repository
  blocker has merged.
- A view or logic issue also waits until the canonical JSON is posted here.
  Do not start or stack that PR before the paste.

### Locked decisions

- <facts this agent must preserve>

### Source material

- Approved proposal: <Notion URL and relevant heading>
- Figma: <exact frame URL>
- Visual contract: <Notion block/heading, approved page timestamp, case IDs>
- Dependency: <Linear issue and PR/artifact URL>

### Code starting points

- Target: `<verified path>` — `<symbol>`
- Pattern: `<verified nearby path>` — `<symbol>`
- Tests: `<verified test path or target>`

### Required skills

Load in this order:

1. `<primary implementation skill>`
2. `<supporting/testing skills>`

### In scope

- <concrete implementation and test deliverables>

### Out of scope

- <adjacent PRs and decisions this issue must not absorb>

### Execution instructions

1. Re-fetch the approved proposal, the visual-contract block, and the exact Figma frame.
2. Treat the visual-contract block as the source of truth for expected behavior. The case IDs in this issue are the locked set.
3. If that block conflicts with Locked decisions, stop and comment on this issue. Do not redesign the contract.
4. If this is a view or logic issue, stop until the canonical JSON is posted on this issue. For each cross-repository blocker, wait until its PR is merged and use that code from the default branch. For the previous issue in this repository, either wait for its merge or stack this PR on its branch.
5. Follow the named skills and verified local patterns.
6. Keep changes within this issue.

### Mock payload and visual proof

For a view or logic issue: use the canonical JSON pasted onto this issue. Do
not generate another payload.

For the issue that produces the payload: create that JSON in this PR, then
validate it with `sdui-component-visualizer` before merging. After merge, paste
that JSON onto each view issue and each logic issue. Do not wait for it to
already be posted here.

For wiring and surface issues: the SDUI payload is not applicable. Do not add
SDUI visual fixtures.

For a shared-view issue: the SDUI payload is not applicable. Screenshot the
design-system component only.

### Acceptance criteria

- [ ] <observable behavior and contract assertions>
- [ ] The repository test-selection skill was run (`kotlin-testing`, `choose-tests-for-changes-frontend`, `choose-tests-for-changes-android`, or `choose-tests-for-changes-ios`).
- [ ] On a view issue, every visual-contract case ID is covered, rendered as its approved difference, or omitted only where the Notion block says this platform skips it. On every other issue, this criterion does not apply.
- [ ] Focused tests, type/build checks, and lint pass.
- [ ] Factory, recommender, and producer payloads were validated with `sdui-component-visualizer`.
- [ ] Visual evidence was reviewed against Figma when UI changes.
- [ ] Exactly one focused PR in `Faire/<repo>` is linked to this issue.

### Handoff

If blocked, comment here with attempts, evidence, and the smallest missing
input. Resume this issue; do not create a duplicate or absorb another issue.

When this issue is `backend-factory`, or `backend-proto` and there is no
factory issue: after the PR merges, produce the canonical JSON once and paste
it onto each view and logic issue. Paste only when every Notion-named case is
instantiated or derived once. Do not paste a partial suite. For
`backend-proto`, run `sdui-payloads-from-existing-usages` once. Clients do not
derive their own deltas.

<!-- sdui-project-task: <step key> -->
```

Use literal Markdown newlines, not escaped `\n`.

## Platform visual proof

### View instructions

Copy this subsection and the matching platform section, including every bullet
under that section, into a `<platform>-view` issue. Do not copy the other
platform sections. Load that platform's `sdui-component-changes-*` skill
first, then its visual-test skill. Add the story, screenshot, or snapshot
suite for every in-scope case. Build each preview from the full pasted JSON
for that case, including absent, empty, and UNKNOWN fields, and save those
fixtures. When there is no logic issue, this issue also owns the mapping
proof.

Use the identical Notion case IDs in story, preview, and snapshot names where
local naming conventions permit. Do not encode preview links until clients
support a new oneof arm.

### Logic issue

Copy only this paragraph into a logic issue. Map the pasted JSON onto the view
issue's saved fixtures. If that mapping cannot reproduce a saved fixture, stop
and comment on the issue. Do not change the fixture, and do not add a
screenshot, story, or snapshot suite.

### Web

- Use a production-shaped `IComponent.build(...)` or `ITile.build(...)` mock.
- Reuse the mock in behavior tests and a Storybook story.
- Follow `screenshot-testing-frontend`; enable Chromatic when supported and compare responsive states with Figma.
- A human accepts intentional Chromatic baselines.

### Android

- Build the renderer and ViewState in this PR. Leave the mapper, ChildViewModel, and plugin for later issues.
- Build each `@PreviewTest` from the full pasted JSON for that case, including absent, empty, and UNKNOWN fields. Save that ViewState fixture. When a logic issue exists, it must reproduce the fixture from the same JSON.
- Follow `screenshot-testing-android`: commit the PNG and validate the focused screenshot.
- Use deterministic `test.faire.com` image URLs.
- Use `sdui-preview-injection` only when this issue asks to preview the change in-line on an existing screen.

### iOS

- Build the SwiftUI view, ViewState, and thin renderer in this PR. Leave the ViewState builder, ChildViewModel, and registrar for later issues.
- Build each snapshot from the full pasted JSON for that case, including absent, empty, and UNKNOWN fields. Save that ViewState fixture. When a logic issue exists, it must reproduce the fixture from the same JSON.
- Follow `snapshot-testing-ios`; commit and review each reference image, using BuildBuddy recording from Linux.
- Use `registerAdditionalSDUIComponents(into:)` only if a snapshot registrar override is required for this view.
