# Review a Faire settings change

Shared review protocol for Faire settings PRs. Each product repository's
`settings-review-<platform>` skill still owns its automated review triggers,
platform-specific rules, false-positive allowlists, and evals. Follow the entry
path below based on how this review was invoked:

- **Deterministic Faire Review dispatch (platform review skill already
  loaded):** Faire Review selects the repo's `settings-review-<platform>` skill
  deterministically via its `file_review_triggers` / `content_review_triggers`
  frontmatter (unaffected by `disable-model-invocation: true`) and mounts this
  file at `.agents/skills/faire-settings/references/review.md` (sibling
  `../faire-settings/references/review.md`). Apply the shared protocol below
  alongside the already-loaded platform review skill — do **not** re-read or
  delegate back to `settings-review-<platform>`.
- **Interactive / standalone review (entered via `faire-settings`):** Because
  all four repo review skills set `disable-model-invocation: true`, they do not
  auto-invoke from the skill catalog. Before reviewing a settings diff in
  `Faire/backend`, `Faire/frontend`, `Faire/android`, or `Faire/ios`,
  **explicitly read** `.agents/skills/settings-review-<platform>/SKILL.md` from
  the repo checkout (canonical four-repo mapping in
  [platform-skills](platform-skills.md)) rather than relying on model
  invocation, and apply its platform-specific rules alongside this protocol.
- **Fallback (review skill absent or outside a product checkout):** If that
  file does not exist in the current workspace, apply this shared protocol
  directly and inspect the target repo's existing settings code and tests.

Whenever mobile clients read or could read the setting (including backend-only
diffs with mobile `serializeToClients` targets), also apply
[settings-mobile](settings-mobile.md).

## Base protocol

1. **Scope** — Review only the files, diff, or PR the caller named; if none was
   named, review the repository's usual base-branch diff. Do not expand scope.
2. **Read PR intent** — Read the PR title, body, and commits. Do not file
   **intended** changes as bugs.
3. **Grounding** — Emit findings only on **changed** lines you can quote, with
   a concrete one-sentence failure case (e.g., _"on input X, Y happens instead
   of Z"_). Drop vague risks, restated-intent items, and speculative _"Verify /
   Consider / Confirm ..."_ comments that ask the author to check something you
   have not checked.

### Shared scope boundaries (don't false-positive)

- Establish the behavior on each branch, effective initial value, audience and
  identifier, concrete client exposure point, and rollback path from the actual
  changed definition, runtime configuration, and consumers. Keep bucket
  selection separate from recording exposure.
- Do not flag a normal 0% / `ZERO_PERCENT` dark launch as dead code.
- Do not critique unrelated business logic that merely sits near a setting read,
  or treat missing/imprecise PR-description prose as a finding.
- Do not turn unchecked cross-repo assumptions into assertions.
- Do not repeat the same finding across multiple lines or files; report one
  comment per distinct defect per setting/contract per PR.

## Generic rollback and wrong-branch checks

- **Wrong base branch (revert PRs).** When a PR reverts a settings change,
  confirm the PR's base branch matches where the original change is live; flag
  if not. If the correct base branch cannot be determined from PR metadata, ask
  the author to confirm in a comment rather than guessing.
- **Wrong surviving branch or inlined literal (cleanup and removal PRs).** When
  removing a setting, verify the surviving code path or inlined literal matches
  the effective production value for every cohort (including fallback/default
  and error handling). Trace remaining consumers, generated code, assignment
  calls, live overrides, and supported shipped mobile builds before removing a
  server field or serialization target. Flag when the wrong branch is preserved
  or an inlined value diverges from production.
- **Rollback symmetry and cross-client revert.** Reverts must restore every
  paired layer the original PR touched (such as definition + FSL configuration,
  or declaration + consumers), following deployment order in reverse. A client
  revert that re-adds a read requires the backend setting and serialization to
  remain live (or a coordinated backend revert), and a backend revert that
  restores client serialization must coordinate with client code paths.
  Reverting a setting does not undo persisted side effects. Apply the owning
  repo's `settings-review-<platform>` skill for platform-specific rollback
  checks.

## Outputs

- **With caller schema** — Follow the caller's output schema exactly.
- **Standalone** — Per finding: severity, `path:line`, quoted change, failure
  scenario, and optional **Fix.**. End with the summary line below. **No
  findings** is valid.

**Summary line.** End standalone reviews with a single line beginning with
literal `**Summary.**`, listing severity counts (`X high, Y medium, Z low`) and
naming the rule areas the findings landed in (or `No findings.` for a clean
review):

```markdown
**Summary.** 0 high, 1 medium, 0 low. Areas: <rule-area-1>, <rule-area-2>.
```

For a clean review:

```markdown
**Summary.** 0 high, 0 medium, 0 low. No findings.
```
