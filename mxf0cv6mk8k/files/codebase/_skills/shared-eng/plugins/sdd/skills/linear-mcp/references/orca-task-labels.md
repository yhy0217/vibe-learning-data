# Linear MCP — `task:*` Orca Label Taxonomy

**Parent skill:** [`../SKILL.md`](../SKILL.md) — read that first for when this reference applies.

---

## Source of truth

The `task:*` label names are **not** owned by SDD — they are defined in the frontend, by
`resolveOrcaTaskTypeLabels` / `toOrcaTaskTypeLabelName` in
`frontend/packages/autobots/autobots-shared/src/autobots/bots/LinearApi/orca/`. Any SDD skill
that needs a `task:*` label mirrors that resolver's behavior rather than inventing its own naming
or list of valid values.

## Resolve-only — never create

- Look up existing labels with `mcp__linear__list_issue_labels` (scoped to the team/project) and
  match by exact name against the `task:*` name the resolver would produce.
- **Never call a label-creation tool** (e.g. `create_issue_label`) to mint a missing `task:*`
  label. Labels are pre-seeded per-team; a missing one is a team-setup gap, not something an SDD
  skill fixes by creating a label on the fly.
- This mirrors the Autobots resolver: Autobots also only resolves `task:*` labels by name against
  what already exists in the team — it does not create them either.

## Fail on missing or ambiguous — do not guess

- **Missing** (no label in the team matches the resolved name) → surface this to the user as a
  blocker naming the exact `task:*` name that could not be found; do not proceed by using a
  different label or by leaving the issue unlabeled if the calling skill's flow depends on that
  label being set. Do not fall back to a "close enough" label.
- **Ambiguous** (more than one label matches, e.g. case-insensitive collisions across a team) →
  surface both candidates and stop rather than picking one.

## Where this applies today

`spec-linear-sync` does not create `task:*`-labeled issues (see its own Non-goals) — this
reference exists for the future Implementation / code-task publisher, which will need to resolve
`task:*` labels per the algorithm above. `spec-linear-sync`'s own general label-omission rule is
in `references/patterns.md`.
