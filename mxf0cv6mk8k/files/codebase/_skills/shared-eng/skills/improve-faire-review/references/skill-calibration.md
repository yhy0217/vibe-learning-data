# Skill-level calibration (high-volume, low-acceptance)

Use this path when the goal is to **raise a reviewing skill's acceptance rate**
and **cut its posted volume**, not when someone pasted one noisy comment URL.

Volunteer complaints are a sampling bias: they point at one PR. The Mode ranking
in `acceptance-by-skill.sql` points at the skills that actually move the
dashboard. Calibrate those.

CREV-191 (fix obvious skill/noise issues from volunteers) is this workflow:
rank → sample across PRs → cluster failure modes → edit the **emitting skill**
→ prove the change on several frozen diffs.

## 1. Rank

Run Query 1 from `acceptance-by-skill.sql`
([Mode](https://app.mode.com/editor/indigofair/reports/f788ef3f6987/queries/7f014672e79f)).
Sort is already `noise_priority DESC`:

```text
useful_rate    = accepted / (judged + non_actionable)
noise_priority = (1 - useful_rate) * LN(1 + posted_comments)
```

`acceptance_rate` (`accepted / judged`) matches the existing resolution_rate
dashboard and **excludes** non-actionable comments. Ranking uses `useful_rate`
so a skill that posts only (or mostly) non-actionable comments still ranks as
noise instead of sorting last with a NULL/`1.0` acceptance.

Pick the top 1–3 skills. Skip `unknown` if it accounts for more than 20% of
`posted_comments` in Query 1 — that means the `finding_id` / trailer join is
degraded and `unknown` is a catch-all rather than a real skill. Otherwise treat
it like any other skill. A skill with `posted_comments` below the volume floor
is not a ranking target even if its rate looks terrible.

To rank skills whose useful rate is **confidently** low (excluding small-n
unlucky skills), sort Query 1 by `wilson_ub ASC` instead. `wilson_lb ASC` does
the opposite: a 1/3 skill ranks ahead of 30/100. Wilson is on `useful_rate`.

`always_review: true` skills (`review-logic-correctness`, `data-impact-check`
in shared-eng) will usually dominate volume. That is expected — they are the
highest-leverage fixes.

**Summaries are a separate lever.** Skills with `include_summary: true` post a
top-level PR comment that **skips** dedup/grading/conflict and is **not** in
`AI_REVIEWER_FINDINGS`. Query 1 filters the posted population to
`#discussion_r` URLs so those `#issuecomment-` summaries never land in
`unknown`. If volunteers hate a skill that "comments on every PR" with a
summary, the fix is the skill's summary guidance (or dropping
`include_summary`), not the grader. `hidden: true` keeps a skill's
summary off the PR: no summary comment and no attribution line, only its hidden
`[//]: # (...)` search markers stay in the review body.

## 2. Sample, then cluster — do not eval every row

Run Query 2
([Mode](https://app.mode.com/editor/indigofair/reports/f788ef3f6987/queries/ea3a8883162b))
with `source_skill` set to the ranked skill. You get three roles:

| `sample_role`             | Polarize as | Why                                                                                   |
| ------------------------- | ----------- | ------------------------------------------------------------------------------------- |
| `suppress_unaccepted`     | `suppress`  | Actionable comment the author did not address (`none`) — the core FP / low-value pile |
| `suppress_non_actionable` | `suppress`  | Should never have been posted as a review comment                                     |
| `catch_guard`             | `catch`     | Accepted (`full`/`partial`) — keep at least one so a suppress-only edit cannot gut it |

Query 2 already caps the sample at **3 rows per (role, repo, PR)** and then
**25 per role**, newest first, so one high-volume PR cannot fill a role.

Read 8–15 excerpts and **cluster by mechanism**, not by file:

- "flags a style nit in a test file"
- "invents a canonical-visits impact on an unrelated migration"
- "restates the PR description as a bug"

Two comments that share a mechanism are one assertion class. Pick **1–2
representative URLs per cluster**, from **different PRs** (and different repos
when the skill runs cross-repo). Cap the eval at **2–4 frozen diffs** and
**≤8 assertions**. More than that and the 3-run loop is too expensive to
finish, which is how overfitting to one volunteer PR happens.

Show the clusters and the chosen URLs to the user before resolving SHAs.

## 3. Multi-diff eval plan

`resolve_comment.py` in this tree (and on `main`) accepts **positional URLs
and one `--polarity`**. It does not take `--suppress` / `--catch`. It **exits**
when URLs do not share a single `(commit_sha, base_sha)` and prints one plan
`{repo, commit_sha, base_sha, assertions[]}` — not `targets[]`.

Build **one invocation per frozen diff** (URLs from the same PR / SHA pair):

```bash
python3 skills/improve-faire-review/scripts/resolve_comment.py \
  --polarity suppress <url> [<url> ...]
```

```bash
python3 skills/improve-faire-review/scripts/resolve_comment.py \
  --polarity catch <url> [<url> ...]
```

Polarity is per invocation. If a suppress URL and a catch URL share a SHA
pair, resolve them separately and merge the `assertions[]` arrays, or run two
evals on that diff.

A skill-level FP repeats across PRs, so proving it on one frozen diff is not
proof. Cap at 2–4 diffs. For each SHA pair, run and grade
`run_orchestrator.sh` before wiping `.stored_answers/` and starting the next.
Three consecutive passes per diff, then push.

The stacked eval-loop PR (#1290) adds `--suppress` / `--catch` and `targets[]`
grouping so mixed polarity and several diffs can be one command. That interface
is not in this PR.

## 4. Default lever: the emitting skill, not the orchestrator

High-volume low-acceptance is almost always domain guidance in that skill's
`SKILL.md` (or its `always_review` / `include_summary` frontmatter):

- Tighten in-scope / out-of-scope so the FP class is dropped at emit time.
- Raise the bar in the skill ("flag for human review only if …"), not a
  repo-specific class name in an orchestrator stage prompt.
- For `review-logic-correctness`, do **not** weaken the emit-all contract to
  hide volume — volume is supposed to die at the grader / review-worthiness
  cut. If this skill ranks worst, the noise is usually "not a logic bug"
  leaking through; fix that with a clearer out-of-scope rule or a stronger
  generic claim-check, not by teaching it one volunteer file.

Reach for an orchestrator stage only when the same FP is emitted by _several_
skills (unverified mechanism, ignoring the diff range).

## 5. Don't overfit the sample

A rule that names the sample's file, symbol, or wording will pass the eval
and fail next week. Write the mechanism ("do not flag X unless Y is in the
diff") so it would have grouped those comments in step 2.

Keep at least one `catch` assertion from `catch_guard` so "drop everything"
cannot look like a pass.
