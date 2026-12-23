---
name: measure-cognitive-complexity
description: >-
  Measure and diff Detekt-based cognitive complexity, cyclomatic complexity, and LOC for one or
  more directories between two git refs (a migration's before/after, two PRs, a historical
  snapshot vs. main), or attribute that delta to one project's own commits when a second,
  concurrent project touched the same files. Use whenever someone asks to measure, quantify, or
  track the complexity impact of a project, migration, or refactor - e.g. "how much did this
  migration affect complexity", "compare cognitive complexity before and after this cleanup",
  "did this project make the code more or less complex", or "how do I separate this project's
  complexity impact from other work touching the same files". Also use it for a repeatable way
  to run this comparison, not just a one-off. Measurement/reporting only - not wired into any
  CI-blocking lint check, no effect on whether a PR can merge.
disable-model-invocation: true
metadata:
  id: 1b8f5838-f64a-44d3-9565-c3148cd3a88f
  version: 4
  product_area: SDUI
---

# Measure Cognitive Complexity

Detekt already ships rules that compute McCabe cyclomatic complexity and SonarSource-style
cognitive complexity for Kotlin - there's no need to write a bespoke complexity heuristic.
This skill scopes those rules to a directory or a specific project's own commits, runs them
at two points, and diffs the results, so "did this project make things more or less complex"
becomes a repeatable question instead of a one-off analysis.

Two scripts, two situations:

- **`measure_complexity.sh`** - "how did these directories change between two refs." Simple,
  fast, but it diffs two _whole snapshots_ - if a second project also touched the same
  directories in that window, the result is their combined effect, not either one alone.
- **`measure_project_complexity.sh`** - "how much did _this specific project_ change
  complexity, even though something else touched the same files at the same time." Takes a
  list of that project's own commits (its PRs' merge commits) and measures only what each
  commit itself changed, which isolates it from concurrent work automatically.

If in doubt, ask: did anything else land in these directories during the window I care about?
If yes (or you're not sure), use the project-mode script - it costs nothing when there was in
fact only one project, and saves you from a silently-contaminated number when there wasn't.

## Mode 1: two-ref directory diff

```bash
.agents/skills/measure-cognitive-complexity/scripts/measure_complexity.sh <before-ref> <after-ref> <dir> [dir...]
```

It prints a before/after table (LOC, SLOC, LLOC, CLOC, cyclomatic complexity, cognitive
complexity, finding count) and the paths to the full per-finding Detekt logs for follow-up.

## How it works

1. Materializes `<before-ref>` and `<after-ref>` each into their own `git worktree` (not a
   plain checkout, so your actual working tree - including any uncommitted changes - is left
   alone).
2. Runs the pinned Detekt CLI (the exact `dev.detekt:detekt-cli` version declared in
   `MODULE.bazel`, read dynamically so the script tracks it automatically as the pin moves)
   against the given directories inside each worktree, using the repo root's
   `complexity.detekt.yaml`.
3. Parses the aggregate "Complexity Report" block Detekt prints on stdout and diffs the two
   runs.
4. Cleans up both worktrees on exit.

The complexity rules involved (`CognitiveComplexMethod`, `CyclomaticComplexMethod`, etc.) are
pure syntactic/AST checks - they don't need type resolution or a compiled classpath, so this
runs as a plain `java -jar` invocation with no Bazel build required.

## Mode 2: attribute complexity change to one project

```bash
.agents/skills/measure-cognitive-complexity/scripts/measure_project_complexity.sh <commits-file>
```

`<commits-file>` is one commit SHA per line (comments after `#` allowed) - typically every
merge commit belonging to one project's PRs, shared-service PRs and final cleanup PRs
included. For each commit, the script measures only the `.kt` files _that commit itself_
touched: the parent's version of files it modified/deleted (the "before" set) vs. the
commit's own version of files it modified/added (the "after" set). Summing every commit's own
delta isolates that commit's contribution regardless of what any other commit - from another
project, before, after, or in between - did to the same files. This is why it works even when
two projects are interleaved in the same directory: a two-ref snapshot diff can't separate
them, but a per-commit diff naturally does, because each commit's own diff never depends on
anything outside itself.

The Before/After totals it prints are the _sum of each commit's own pre/post state_, not one
coherent snapshot of the tree at a single moment - only the Delta is a meaningful "this
project changed complexity by X." Say that out loud when reporting results; don't describe
the Before/After numbers as "the codebase's complexity was N before this project."

### Resolving a project into a commit list

This step requires the GitHub MCP (for PR state/merge_commit_sha lookups) and whichever project
tracker is in use - the Linear MCP when the project is tracked in Linear, or GitHub
milestone/label queries via the GitHub MCP otherwise. The general approach:

1. Collect every merged PR linked to the project's tracking issues (a Linear project, a GitHub
   milestone/label, etc.). Don't stop at the first PR per issue - migrations in this repo
   commonly stack a shared-service PR, an add-and-wire PR (new recommender gated off), and a
   much-later cleanup PR (deletes the legacy class + its setting flag) as three separate PRs on
   the same tracking issue.
2. Don't assume every cleanup PR is linked to the same tracking issue, or even the same project.
   This isn't hypothetical - it happened while building a real commit list: a legitimate cleanup
   PR for a migration's dead code was filed under a sibling Linear project, authored by a
   different engineer, after the tracker had already marked the migration "Done". A tracker's
   silence isn't proof a cleanup PR doesn't exist - if a cleanup you'd expect (a fully-ramped
   setting, a class that should be dead) doesn't show up in the tracking issues, search GitHub
   directly for the class/setting names the migration introduced.
3. If a tracker's attachments are sparse or look retroactively bulk-logged (an issue's
   completed/created timestamps only seconds apart is a tell), don't rely on tracker links at
   all - search GitHub directly for the symbols the project introduced (new class names, DSL
   primitives, setting names), plus an `author:<primary author> committer-date:<range>` sweep,
   then manually triage each hit against the project's actual scope.
4. Watch for a second, unrelated project run by the same author in the same directories during
   an overlapping window - an author+date-range sweep will surface both. Triage each candidate
   commit individually against the project's real scope (symbol names, PR description content),
   not just by author/date/directory.
5. Free-text tracker fields lie or go stale (a "Stage: PR2 done" field can be wrong; a linked PR
   can turn out closed, superseded, or still a draft) - and so can secondary tracking docs (a
   dashboard or status page can miss a PR, or attribute it to the wrong project). Verify every
   candidate PR directly against GitHub (state, `merged`, `merge_commit_sha`) - never trust any
   tracker's "merged" language, or a dashboard's own PR list, without checking, and never
   silently drop a PR flagged as superseded/closed without confirming that on GitHub too
   (tracker text can be wrong in either direction).
6. Write the confirmed merge commit SHAs to a file, one per line. Annotating each line with a
   short category tag (e.g. `# PR#123 title (surface-migration)`, `(cleanup)`, `(rollout)`)
   costs nothing and later lets you break the per-commit CSV down by category, or compute a
   sub-scope total (e.g. excluding one-time framework-build PRs) - all without changing the
   script itself. Oldest-first is a nice convention but not required. Then run
   `measure_project_complexity.sh` on it.

## Why this doesn't need Bazel or SonarCloud

- The repo's normal CI-blocking Detekt run (`detekt.configs.bzl`'s `DETEKT_CFGS`) only
  loads `detekt.yaml` and `faire.detekt.yaml`, where `CognitiveComplexMethod` is disabled and
  `CyclomaticComplexMethod`'s threshold is set high enough (180) to be a no-op. This skill's
  `complexity.detekt.yaml` is a separate, unwired config used only for this kind of ad hoc
  measurement - running it never affects the CI-blocking lint gate or any PR's mergeability.
- No SonarCloud/SonarQube instance exists in this repo. Detekt's own console "Complexity
  Report" already gives the aggregate numbers; don't suggest standing up hosted tooling for
  a repeatable script.

## Config note: always use HEAD's copies

The script always uses the **current** (HEAD) `complexity.detekt.yaml` and Detekt CLI version
for _both_ refs, never whatever a historical ref happened to have. This is deliberate, not a
shortcut: a fair before/after diff needs one fixed toolchain and rule config on both sides,
and an older ref may not even contain `complexity.detekt.yaml` at all (it's newer than a lot
of history). If you ever need different thresholds, edit the repo-root
`complexity.detekt.yaml` first, then re-run - don't fork a copy for one comparison.

If you hit a "Property ... is misspelled or does not exist" error, the Detekt CLI version
pinned in `MODULE.bazel` has changed and some rule properties were renamed upstream (this
happened once already - `complexity.detekt.yaml` was written against pre-rename property
names like `threshold`/`functionThreshold` and silently never ran until it was fixed to use
the current `allowedComplexity`/`allowedFunctionParameters`/etc. names). Run
`java -jar <detekt-cli.jar> --help` and look at the reported "Allowed properties" list for
the failing rule to find the new names, and fix `complexity.detekt.yaml` in place.

## Caveats to relay to whoever is reading the results

These aren't edge cases to code around - they're things a raw number diff can't tell you, so
say them out loud when reporting results:

- **Directory renames aren't followed.** If a directory moved between the two refs (common
  during a service/module extraction), run the script once per historical path and add the
  totals yourself - don't assume the same path string still resolves to the same code.
- **Mid-migration scaffolding inflates both sides.** Dual-binding gates, parity-test code, and
  "both paths alive" scaffolding add complexity that has nothing to do with the real
  before/after shape. Either bracket the _entire_ migration (start ref before it began, end
  ref after all scaffolding was torn down, so it nets to zero) or strip that code from both
  runs before comparing.
- **This only measures the own-cost term for the directories you gave it.** If the project
  also changed a shared/amortized layer (e.g. shared builders or converters used by many
  callers), measure that layer with its own separate invocation rather than assuming it nets
  out - a win in the scoped directories can be funded by growth somewhere shared.
- **Feature deltas aren't controlled for automatically.** If the two snapshots also contain
  genuinely new features (not just restructuring), the diff mixes "architecture got simpler"
  with "we shipped more stuff." Scope the directories/refs to isolate shared
  scaffolding/recommenders where possible, and call out net-new feature code explicitly rather
  than let it hide inside the topline delta.
- **This is a measurement tool, not a gate.** It has no bearing on whether any PR can merge.
  If someone wants to turn a complexity threshold into a blocking check, that's a distinct,
  much bigger decision (rollout, false-positive tuning, `detekt.configs.bzl` wiring) -
  don't conflate the two.

Mode 2 (project attribution) specifically:

- **An incomplete commit list understates the project.** If the tracking issues missed a PR
  (a stacked PR nobody linked back to the ticket, a cleanup PR filed months later under a
  different label), that PR's contribution just doesn't show up - there's no way for the
  script to notice it's missing. Say how the commit list was assembled and flag any known
  gaps, don't present the number as complete just because the script ran cleanly.
- **A PR that touches other unrelated `.kt` files pulls in noise.** The script doesn't know
  which files "belong" to the project beyond what that commit touched - if a PR incidentally
  reformats or touches a file outside the project's real scope, that file's delta is included.
  Skim the per-commit CSV for outlier `files_changed` counts if a result looks surprising.
- **Pure settings/rollout PRs are a free correctness check.** A PR that only flips an FSL
  percentage or enables/disables a setting, with no real `.kt` logic change, should show ~0 for
  every metric in its CSV row. A nonzero delta there is a signal to check whether the commit
  actually changed more than settings, or whether it was miscategorized - not a reason to drop
  it from the measurement; every commit stays in, regardless of category.
