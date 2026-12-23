# Orchestrator pipeline: where findings live and die

This is the diagnostic map for the iteration loop. The orchestrator is a chain of stages;
a finding is _emitted_ by a review stage and then either survives or is _suppressed_ by a
later stage. To change the orchestrator's behavior you have to find the **one stage**
responsible for the symptom and edit **its** prompt — editing the wrong stage wastes runs.

All artifacts for a run live under:

```text
<target-repo>/.stored_answers/code-review-orchestrator/<repo>_sha_<short12>/
```

where `<short12>` is the first 12 chars of the canonicalized `commit_sha`.

## The survival chain

A finding must pass every gate below to reach the final output. Read them in order; the
stage that _should_ have stopped a noise finding (or that wrongly stopped a wanted one) is
your edit target.

| #   | Stage (op)               | Kind                             | Writes                                                                                                                                                    | Role                                                                                                                                                                                                                                                                                                                                                                           |
| --- | ------------------------ | -------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 1   | `fetch_sha_metadata`     | script                           | `pr.diff`, `changed_files.txt`, `changed_lines.json`, `pr_summary.json`                                                                                   | The frozen inputs every stage reads. `changed_lines.json` is the deterministic `+` line set for stage-8 anchoring.                                                                                                                                                                                                                                                             |
| 2   | `discover_skills`        | script                           | `selected_skills_deterministic.json`                                                                                                                      | Picks skills via frontmatter triggers (`always_review`, `file_review_triggers`, `content_review_triggers`).                                                                                                                                                                                                                                                                    |
| 3   | `select_context_skills`  | **prompt**                       | `selected_context_skills.json`                                                                                                                            | Semantically picks skills whose `description` matches the diff.                                                                                                                                                                                                                                                                                                                |
| 4   | `merge_skill_selections` | script                           | `selected_skills_merged.json`                                                                                                                             | Union of 2+3. This is the list of reviewers that ran.                                                                                                                                                                                                                                                                                                                          |
| 5   | `compute_review_sets`    | script                           | `selected_skills_with_review_sets.json`, `review_sets.json`                                                                                               | Scopes each skill by its `scope_filter` frontmatter; computes per-skill review sets and **drops scoped skills matching no changed files**.                                                                                                                                                                                                                                     |
| 6   | `perform_reviews`        | **prompt** (fan-out per skill)   | `findings/<skill_id>.json`                                                                                                                                | Emits findings. Holds the **Review-worthiness gate**, the **Incremental PRs reachability rule**, the **Diff-range anchor rule**, and (when scoped) the **Scope restriction**.                                                                                                                                                                                                  |
| 7   | `cursor_review`          | **prompt** (`claude-sonnet-5-5`) | `findings/cursor_review.json`                                                                                                                             | Breadth augmenter with its own prompt (not the retired out-of-process `codex_review`); emits findings too (never scoped). A rule added to stage 6 does NOT reach it — mirror the rule here.                                                                                                                                                                                    |
| 8   | `merge_findings`         | script                           | `graded/surviving_findings.json`, `graded/filtered_findings.json`                                                                                         | Stamps canonical IDs; **drops generated-file findings, scoped findings outside a skill's review set (`out_of_review_set`), and findings whose line_range doesn't intersect a changed (`+`) line in `changed_lines.json` (`out_of_diff_range`)**. On incremental PR rounds, `pr.diff` may retain hunk context while `changed_lines.json` holds only true incremental additions. |
| 9   | `apply_dedup_filter`     | **prompt**                       | `dedup/decisions.json`; script `write_dedup_findings` then writes `dedup/surviving_findings.json`, `dedup/filtered_findings.json`                         | Decides semantic duplicates (`filtered_dedup`) and dups of existing PR comments (empty in SHA mode), and how the kept finding is reworded. The script applies the decisions.                                                                                                                                                                                                   |
| 10  | `grade_finding`          | **prompt** (fan-out per finding) | `grading/verdicts/<idx>.json`                                                                                                                             | Per-finding accept/reject: groundedness, actionability, the **incomplete-path cut** (Step 4, `grader_reason` prefix `incomplete-path:`, all modes), the **stated-intent cut** (`grader_reason` prefix `stated-intent:`, all modes), and the **review-worthiness cut for stylistic nits** (Step 5, non-swarm).                                                                  |
| 11  | `merge_grading_verdicts` | script                           | `grading/surviving_findings.json`, `grading/filtered_findings.json`                                                                                       | Applies the verdicts (`filtered_grader`).                                                                                                                                                                                                                                                                                                                                      |
| 12  | `resolve_conflicts`      | **prompt**                       | `conflict/decisions.json`; script `write_conflict_findings` then writes `conflict/surviving_findings.json` ← **FINAL**, `conflict/filtered_findings.json` | Decides skill contraventions (`filtered_skill_contravention`) and conflict-cluster losers (`conflict_suppressed`). The script applies the decisions and adds `conflict_annotations`.                                                                                                                                                                                           |
| 13  | `output_local_comments`  | script                           | `local_review.txt`                                                                                                                                        | Human-readable render of the final survivors.                                                                                                                                                                                                                                                                                                                                  |

The **prompt** stages (3, 6, 7, 9, 10, 12) are the survival-chain editable levers.
Scripts are deterministic plumbing — don't try to fix behavior by editing them.
There is one more **prompt** stage off the chain, `check_unresolved_comments`
(production/swarm-only; not exercised by `local` eval runs), described below.

In `production` mode the terminal output branches deterministically off
`conflict/surviving_findings.json`: `post_github_comments` posts the survivors as
one inline COMMENT review when there are findings, and `approve_pr` submits an
APPROVE review when the file is empty. Both are scripts gated on
`mode == 'production'`; they are mutually exclusive for the review _event_
(the findings list is either empty or not). They are not exclusive for
approval _state_: GitHub does not treat a later COMMENT as replacing a prior
APPROVE, so `approve_pr` dismisses any still-live faire-review APPROVE when it
is not approving (findings present, or unresolved existing comments) — including
an approval left on an older commit.

**Approval gate on existing PR comments.** Before `approve_pr` will approve on an
empty findings list, the `check_unresolved_comments` prompt stage (depends on
`apply_dedup_filter`) evaluates every existing PR comment in the
`unresolved_gate` slice of `pr_comments.json` — from faire-review's own earlier
runs, other AI reviewers, and human reviewers — and judges which are unresolved
actionable concerns the current code still does not address. It writes the
unresolved ones to `comments/unresolved_comments.json`. `approve_pr` reads that
canonical artifact and **withholds approval whenever it is non-empty** — an
already-flagged concern remains open regardless of whether this run reproduced
it. Instead of going silent, it posts a new PR issue comment explaining the
withhold ("no new findings of my own, but address the existing comments"),
naming the reviewed head SHA and carrying a hidden `faire-review-blocked-external`
marker. Earlier withhold comments are never edited, so every re-run is visible.

**CREV-377 author + advisory-bot handling.** `fetch_pr_metadata` precomputes
two slices of `pr_comments.json` so no LLM stage has to apply these rules:

- `unresolved_gate` keeps **all** the PR author's comments but flags them
  `blocking_eligible: false`. They can never withhold approval — that replaced
  the LLM-judged CREV-267 "author future-work note" exception, which did not
  work; there is no prompt guidance left on the subject. They stay visible
  because an author's "done" / "intentional" is what closes a _reviewer's_
  concern, including a top-level reviewer issue comment, where GitHub provides
  no `in_reply_to_id` to link question and answer. `approve_pr` drops every
  author-written entry from `unresolved_comments.json` regardless, so the
  blocking decision stays deterministic.
- `dedup_pool` **omits** the author's comments entirely, and
  `apply_dedup_filter` compares only against it. An existing comment may
  suppress a current-run finding only because that comment will itself hold the
  PR to the concern; an author comment no longer does, so deduping against one
  would drop the concern on the floor and auto-approve the defect.
- Advisory validation-workflow comments — shared-eng's "Skill Review" /
  "Agent Review" / "Agent Package Review" issue comments, which say outright
  they are not required to merge — are dropped from `pr_comments.json` at
  fetch. Matched on a bot author **plus** a `<!-- skill-reviewer -->`-style
  marker, so a human quoting the marker is kept.

**CREV-329 bot impact-only exception.** Bot-authored **top-level** issue comments
that only report PR impact or CI analysis (e.g. Codeless Tests / `<clci>` reports
listing tables changed and schema advisories) are treated as resolved and must
not block approval. `fetch_pr_metadata` also drops matching comments
deterministically before the gate runs. Human reviewer concerns and AI inline
review findings remain blocking when unresolved.

## `grading_outcome` / filter reasons

Every suppressed finding lands in a `*/filtered_findings.json` with a label telling you
which stage killed it:

- `out_of_diff_range` — stage 8, line_range didn't touch an eligible line in
  `changed_lines.json` (when that path is passed — as the orchestrator always
  does — a missing/malformed artifact fails the step instead of falling open to
  `pr.diff`; also reused for generated-file drops). Legacy/manual callers that
  omit `--changed-lines-path` still parse `pr.diff`.
- `out_of_review_set` — stage 8, a scoped skill (one with a `scope_filter`)
  emitted a finding on a file outside its review set. Pre-dedup debug label only,
  like `out_of_diff_range`; the dedup stage re-buckets it as `filtered_threshold`.
- `filtered_dedup` (+ `dedup_reason`) — stage 9. Carries `dedup_canonical_id`
  when deduped against another current-run finding; **omits** it when deduped
  against an existing PR comment (those are not re-evaluated by
  `check_unresolved_comments`; the gate reads `unresolved_gate` directly).
- `filtered_grader` — stage 10/11 (read the matching `grading/verdicts/<idx>.json` for the
  `grader_reason`).
- `filtered_skill_contravention` (+ `contravened_skill_id`) — stage 12.
- `conflict_suppressed` (+ `conflict_winner_id`, `conflict_reason`) — stage 12.
- `filtered_threshold` — a carried-forward bucket; may appear on findings filtered before dedup.

## Diagnosing NOISE you want to suppress

The finding reached `conflict/surviving_findings.json`. Open it, find the offending finding,
note its `id`, `skill_id`, and (local mode only) `debug_reason` — the reviewer's own
justification. Then ask _which gate should have stopped it_ and edit that gate:

- **It's a stylistic nit / pure authoring opinion** (DRY, "extract literal to const",
  naming, "I'd write it differently") and the code is correct as written → it should have
  died at stage 10's review-worthiness cut, or never been emitted at stage 6's
  review-worthiness gate. Strengthen the **non-swarm branch** of `grade_finding` Step 5
  (most targeted) and/or the `perform_reviews` Review-worthiness gate. Make the rule
  _general_ (name the class of nit), not specific to this file.
- **It's "not wired / no callers / has no production effect"** on a unit this PR
  introduced without touching the registration / call site, and the PR does not claim
  to complete that path → it should have died at stage 6/7's Incremental PRs rule, or
  at stage 10's **incomplete-path cut** (`grader_reason` prefix `incomplete-path:`).
  That cut applies in **all modes** (including swarm): it is a false-positive class, not
  a nit-tolerance setting. Do not tighten groundedness — these findings are typically
  _grounded_. Mirror the rule in `cursor_review`; a change to only `perform_reviews`
  does not reach it.
- **It questions a design choice the PR title or description already explains** (a
  trade-off, scope limit or deliberate omission the author stated) → it should have died
  at stage 6/7's "Design choices the PR description already explains" rule, or at stage
  10's **stated-intent cut** (`grader_reason` prefix `stated-intent:`, all modes). Keep
  findings that show the code does not do what the description says, or a concrete defect
  the PR introduces, even one the description acknowledges; only an acknowledged
  pre-existing defect is dropped.
- **The claim is wrong / ungrounded** (the reviewer misread the code) → stage 10's
  verification (Step 2) was too lenient. Tighten what "verify every material claim" demands
  for this shape of claim. The `grader_reason` in the verdict file tells you why the grader
  accepted it.
- **A skill flagged something outside its own subject** (a reference or how-to skill
  commenting on tool configuration, workflow structure, or general logic it does not
  cover) → stage 6's **Stay inside the skill's domain** rule. When a skill keeps doing
  this, give it a "review lens" section that lists its in-scope finding classes and
  says everything else is out of scope (see `entity-change-log`, CREV-316).
- **It asserts a tool, MCP namespace, env var, secret, or service "does not exist /
  is unavailable"** in the change's target runtime, judged against the reviewer's own
  session → stage 6's and stage 7's **review session is not the code's runtime** rule,
  backed by stage 10's **runtime-availability** cut. Only repo content that defines the
  target runtime can establish that claim.
- **It's a real concern but about unchanged/pre-existing code** → stage 6's Diff-range
  anchor rule (the finding should never have anchored there). Reinforce that the finding
  must be about new/changed code, not re-homed onto a nearby `+` line.
- **One skill emits a whole class of noise** → you have two good levers, and either is fair
  game: fix it at the **source** (the emitting skill's own `SKILL.md` — clarify the guidance
  so it stops emitting the false positive) or at a **shared gate** (stages 6/10 — catch it
  across skills). Source fixes are often cleaner and more general; gate fixes also catch the
  same class of noise from other skills and from `cursor_review` (mirror gate rules into
  stage 7's own prompt — it does not inherit stage 6's). Pick based on the diagnosis
  and the user's direction — don't default to the gate. **A gate fix must be domain-agnostic:**
  if suppressing the noise at a stage prompt would require naming a specific framework, class,
  or convention, that's the signal it belongs in the source skill instead — the orchestrator
  reviews every repo and must stay generic.

Confirm your edit lands in the branch the eval exercises: eval runs are `local` (non-swarm),
so the `{% if mode != 'swarm' %}` side is what runs.

## Diagnosing a MISS you want to catch

The wanted finding is absent from `conflict/surviving_findings.json`. Trace it backwards to
find where it died (or whether it was ever born):

1. **Is it in any `findings/<skill>.json`?**
   - **No** → it was never emitted.
     - Was a skill that _would_ catch it even selected? Check `selected_skills_merged.json`.
       If not, the fix is stage 2 (frontmatter triggers on the skill) or stage 3
       (`select_context_skills` prompt — make it pick the relevant skill for this diff).
     - If the right skill ran but stayed silent, the skill's own prompt/coverage or stage
       6's investigation strategy / review-worthiness gate suppressed it. Loosen the gate or
       improve the skill's guidance. (If the skill was _dropped_ before running, check
       whether its `scope_filter` matched no changed files at stage 5.)
   - **Yes** → it was emitted but dropped. Find it in the `*/filtered_findings.json` files
     by `id` and read the label:
     - `out_of_diff_range` → it anchored off the diff; the reviewer mis-cited the line.
     - `filtered_dedup` → it was merged into a canonical finding (check whether the canonical
       actually covers the concern; if so, this is fine — the concern survives under another
       id). If wrongly deduped, tighten stage 9's duplicate definition.
     - `out_of_review_set` → a scoped skill emitted it on a file outside the skill's
       `scope_filter` review set. If the file _should_ be in scope, fix the filter rule in
       `review_filters.py` (or the skill's `scope_filter` frontmatter).
     - `filtered_grader` → the grader rejected it; read the `grader_reason`. Stage 10 was too
       strict (over-verification or an over-broad nit cut). Loosen it for this class.
     - `conflict_suppressed` / `filtered_skill_contravention` → stage 12 chose against it;
       read `conflict_reason` / the contravened skill.

Fix the earliest stage in the chain that's wrong — fixing a late stage won't help if the
finding never gets emitted upstream.

## Useful one-liners while diagnosing

```bash
A=<target-repo>/.stored_answers/code-review-orchestrator/<repo>_sha_<short12>

# final survivors (what got posted)
jq '.findings[] | {id, skill_id, file_path, line_range, severity, confidence, description}' "$A/conflict/surviving_findings.json"

# everything that was suppressed, with the reason
jq '.findings[] | {id, skill_id, grading_outcome, file_path, line_range, description}' "$A/conflict/filtered_findings.json"

# which reviewers ran
jq '.merged_skills[] | {id, triggered_by}' "$A/selected_skills_merged.json"

# a specific finding's grading verdict (idx is its position in the graded set)
cat "$A/grading/verdicts/<idx>.json"
```
