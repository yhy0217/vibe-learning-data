---
name: improve-faire-review
description: >
  Automated eval loop for improving Faire Review. Turns reviewer feedback into a proven
  change: resolves the frozen diff the feedback is about (commit_sha + base_sha), changes
  the right lever (any stage prompt or a reviewing skill, shown to you first), re-runs the
  full pipeline in SHA mode, and LLM-judges the surviving findings against the feedback —
  looping until the behavior holds across 3 consecutive runs, then pushes the branch.
  Use this to suppress a noisy or false-positive AI review comment,
  make the orchestrator catch a finding it missed, or act on general review-quality
  feedback. Trigger on bot-posted review-comment links ("stop flagging this"), Slack
  permalinks that embed those links, free-text like "Faire Review is too nitpicky about X"
  or "it should have caught Y", or "calibrate / tune the code review orchestrator". Not for
  creating a review skill or reviewing a single PR.
metadata:
  product_area: AI_TOOLS
  id: 305bdc6f-dc59-4d66-bf29-554d192d7761
  version: 23
  stability: experimental
---

# Improve Faire Review

Faire Review (the `code-review-orchestrator` profile) is a multi-stage LLM pipeline.
Its behavior — what it flags, what it suppresses — is governed by the prompts written inline
in `faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml` **and** by the reviewing
skills it loads. When it posts a noisy comment or misses a real bug, the fix is a change to
_some_ part of that machinery — and you have **carte blanche** over the whole orchestrator:
any stage prompt (discovery, review, dedup, grading, conflict resolution), a reviewing
skill's own `SKILL.md`, or even the pipeline structure. Do not assume the grader is the
lever; diagnose, then pick the most effective and most general fix.

**The orchestrator must stay generic — this is the hardest constraint here.** It reviews
every repo (backend, frontend, ios, android), so its stage prompts must never carry repo- or
domain-specific knowledge: a particular framework, class, setting, or convention. That kind
of knowledge belongs in the **reviewing skill that owns the domain**, which is almost always
where a domain-specific false positive should be fixed — at its source. Reach for an
orchestrator-stage-prompt change only when the rule is genuinely cross-domain (e.g. "verify a
claim against the observed code, don't assert a mechanism you didn't confirm"). The moment you
find yourself naming a specific class or framework in a stage prompt, stop: that's an overfit,
and it belongs in a skill, not the orchestrator.

The hard part is that this machinery is **non-deterministic**. A change that makes the
noise disappear on one run can let it slip through on the next. The whole point of this
skill is to close that gap: freeze the exact diff the feedback is about, change the right
thing, re-run the full pipeline against the frozen diff, and have an LLM judge check the
result against what you actually wanted — then _prove the change holds_ by requiring three
consecutive clean runs before pushing. It automates the manual "tweak, re-run, eyeball the
output, repeat" loop that you'd otherwise do by hand.

This skill is **collaborative, not silently autonomous**: it shows you the diagnosis and the
proposed change and gets your direction before iterating, and again before pushing. The
orchestrator has many moving pieces and is high-stakes; you stay in the loop on what changes.

## Two kinds of input

**1. GitHub review-comment links (the common case).** One or more inline comments the bot
posted on the _same_ PR — therefore the same diff. Almost always these are **noise you
want gone**: the orchestrator flagged something it shouldn't have. The skill fetches each
comment, recovers the frozen diff (`commit_sha` + `base_sha`), and turns each into a
_suppress_ assertion ("a future run on this diff should NOT produce a finding like this").
A Slack permalink to a complaint about a posted comment is this case too: extract the
GitHub `#discussion_r` URL (the local runner does this) and continue as a comment link.

**2. General feedback or free-text examples (the fuzzier case).** Either polarity —
"stop being so nitpicky about test-file style" (suppress) or "it should have caught this
missing null check" (catch). There is no diff attached, so the skill's first job is to
**turn the feedback into concrete examples** (a diff + an expected behavior) and **confirm
with you that they capture your intent** before running anything. Vague feedback evaluated
against the wrong examples just bakes in the wrong lesson, so do not skip the confirmation.

Both paths converge on the same artifact: a small set of **assertions** tied to a frozen
diff. Everything after that is identical.

---

## Step 1 — Build the eval target

Produce an _eval plan_: the repo, the frozen diff (`commit_sha`, `base_sha`), and a list of
assertions. SHA mode needs full 40-char SHAs, and `base_sha` must be an ancestor of
`commit_sha` (the pipeline rejects non-ancestor pairs before any model call).

**From comment links (or a Slack permalink that embeds one):** prefer the local runner —
it resolves comments, corrects `base_sha` with `git merge-base`, checks prerequisites,
and writes the eval log:

```bash
python3 skills/improve-faire-review/scripts/run_local.py \
  <comment-url-or-slack-permalink> \
  --concern "the disputed mechanism, not the whole comment" \
  --dry-run
```

Pass `--concern` with the false or missing _mechanism_ (e.g. "invented MySQL join
incompatibility from VARCHAR width mismatch"). The default copies the whole comment into
`concern`, which is too broad — a suppress eval would then treat any mention of a nearby
convention as the same finding.

`--dry-run` stops after the plan and does not need a Cursor key. Drop it (or pass
`--passes 1`) for a diagnostic SHA-mode run; `--passes 3 --skill-patch <diff>` for the
stability loop after you have edited. If merge-base collapses to `commit_sha` (the PR is
already merged), pass `--base-sha` with the historical fork point — it overrides on the
comment-URL path. The lower-level resolver is still
`scripts/resolve_comment.py` if you only need the JSON plan: it now applies merge-base
itself when a target checkout is available, instead of emitting the PR's current
`baseRefOid` (often not an ancestor after rebase). Each comment becomes one _suppress_
assertion.

**From general feedback:** draft 1–3 concrete examples — each a real `(repo, commit_sha,
base_sha)` plus the expected behavior in plain language ("no finding about X near
file:line" / "a finding flagging the missing null check at file:line"). Prefer real diffs
you can point at; if you have none, ask the user for representative SHAs rather than
inventing them. **Show the examples and the assertions you derived, and confirm they match
the user's intent before proceeding.**

Keep the eval plan and the per-run log in a **local, gitignored** file (default
`.local/improve-faire-review/<slug>.md` — `**/.local/` is in the repo's `.gitignore`, so it
won't be committed; a `.scratch/` path is _not_ reliably ignored across clones). It's your
working record for the loop, not something to commit — eval results don't belong in the repo,
and committing them gets noisy fast. See `references/grading.md` for the exact assertion shape.

---

## Step 2 — One-time setup

The eval runs the orchestrator against a real checkout of the **target** repo (the one the
diff lives in), not against `shared-eng`.

- **Check prerequisites** (`references/running.md`, or `run_local.py --dry-run` which
  prints the same report): the `faire-agent` binary, `ANTHROPIC_API_KEY` in the
  environment (both the orchestrator and `grade_fixture.py` run on the Claude client:
  `claude-haiku-5-5` at `effort: medium` for the mechanical stages including
  `grade_finding`, `claude-sonnet-5-5` at `effort: high` for the reviewing stages),
  and `gh` authenticated. Without `ANTHROPIC_API_KEY`, stop at `--dry-run` and treat
  SHA-mode proof as outstanding. The `codex` CLI and Cursor API keys are not used by
  the orchestrator or `grade_fixture.py`. The wrapper locates the runner; the key is
  yours to provide.
- **Locate the target checkout.** `../<repo>` relative to `shared-eng` (e.g. `../backend`,
  `../frontend`), or pass `TARGET_REPO_DIR` to point at a dedicated eval checkout. Running
  against a throwaway/secondary checkout is safer — the orchestrator detaches HEAD and wipes
  `.stored_answers/` in whatever checkout it targets.
- The wrapper symlinks `shared-eng` skills into the target repo's `.agents/skills/` so skill
  discovery matches production, and wipes `.stored_answers/` before each run for a clean
  slate. You don't need to do this by hand.
- **Work on a dedicated feature branch in the repo you'll change** (not `main`): `shared-eng`
  for an orchestrator-stage edit, or the reviewing skill's own repo (e.g. `backend`) for a
  skill edit. All edits, per-run commits, and the final push target that branch. The eval
  still runs via the shared-eng orchestrator against the target checkout regardless of where
  the fix lands.
- **Keep the eval checkout separate from your branch when the fix lives in the target repo.**
  The eval detaches the target checkout's HEAD at `commit_sha`. If that's the _same_ checkout
  holding your feature branch, the per-run commits and push would land on the detached eval
  commit, not your branch. So for a target-repo skill fix, point `TARGET_REPO_DIR` at a
  dedicated/throwaway checkout for the eval (inject the edit with `SKILL_PATCH`), and keep
  your feature branch — where the audit-trail commits and push happen — in a different
  working copy. (For an orchestrator-stage fix this is automatic: the branch is in
  `shared-eng`, the eval detaches `backend`.)

---

## Step 3 — Diagnose before editing

Do **one diagnostic run first**, before changing anything, so you can see the current
behavior and — crucially — _where in the pipeline the finding lives_. A noise finding that
reaches the final output survived every suppression stage; a missed finding died at some
specific stage (or was never emitted). Editing blind wastes runs.

```bash
python3 skills/improve-faire-review/scripts/run_local.py \
  <comment-url> --concern "..." --passes 1
# or, if you already have the SHA pair:
skills/improve-faire-review/scripts/run_orchestrator.sh <repo> <commit_sha> <base_sha>
```

Then trace the finding through the per-stage artifacts and read
`references/orchestrator-pipeline.md` to map the symptom to the **component most likely
responsible** — which may be a stage prompt, a reviewing skill's own `SKILL.md`, skill
discovery, or the pipeline structure. Check _both_ where a noise finding survived (which gate
should have caught it) _and_ where it was born (which skill emitted it, with what
justification): fixing noise at its source — the emitting skill's guidance — is often cleaner
and more general than catching it downstream at a gate. Run in `local` mode (the wrapper does
this) because local mode keeps the `debug_reason` field on each finding — the reviewer's own
explanation of why it emitted, the single most useful signal for diagnosis. Form a hypothesis
about the _minimal_ effective change and note it in the local run log.

**Classify the root cause before choosing a lever.** Is it **generic** — a reasoning failure
any reviewer should avoid (asserting an unverified mechanism, ignoring the diff range) — or
**domain-specific** — does it hinge on a particular framework, class, or convention (how a
test harness replays state, what a specific helper does)? Generic causes can be fixed in an
orchestrator stage prompt; domain-specific causes must be fixed in the reviewing skill that
owns the domain, to keep the orchestrator generic (see the constraint above). Most
"why did it flag this" cases are domain-specific and belong in a skill.

**Grading-only fixture.** Full SHA-mode silence is not a pass for a `grade_finding` edit:
if `perform_reviews` never re-emits the noise, the grader never ran. Seed the posted
comment into `dedup/surviving_findings.json` and A/B the grader prompt with
`scripts/grade_fixture.py` (prepare → grade → merge only; `execute-profile` has no
`--start-at`). Pass = the new prompt rejects the fixture for the unverified mechanism, not
as style-only. If the **old** prompt also rejects, this example cannot prove the edit —
keep the grader change as a backstop and treat the emitting-skill fix as the proven lever.
Catch-guard with one finding whose engine claim is actually true; the new prompt must still
ACCEPT it.

```bash
python3 skills/improve-faire-review/scripts/grade_fixture.py \
  --repo backend \
  --commit-sha <40-char> --base-sha <40-char> \
  --finding fixture.json \
  --prompt-ref main \
  --prompt-ref new=<grader-branch> \
  --dry-run
```

`--finding` is JSON `{text, file_path, line_range}`. `--comment-url` a GitHub
`#discussion_r` link derives the same fixture from the posted comment. `--dry-run` prints
the four-op profile and commands without spending API calls.

---

## Step 4 — Propose the change and get direction

Before editing anything, present to the user: the diagnosis (where the finding is born and
where it survives), the lever(s) you're considering (e.g. tighten the `grade_finding`
claim-check, _or_ clarify the emitting skill's guidance, _or_ a structural change), and the
specific edit you propose — ideally as a concrete before/after. Get their direction on which
lever to pursue. The orchestrator is high-stakes and has many interacting parts; a quick
check here avoids burning multi-minute runs on the wrong lever, and the user often knows
which part they'd rather change. Re-check with them if the diagnosis shifts mid-loop.

---

## Step 5 — The iteration loop

Repeat until three consecutive passes:

1. **Apply the directed change.** It can be anywhere in the orchestrator: a stage prompt in
   `code-review-orchestrator.yaml`, a reviewing skill's own `SKILL.md` (to fix noise at the
   source), skill discovery, or a structural change — whatever the diagnosis and the user's
   direction pointed to. If that change **adds or edits a `script:` Python file**, follow
   **faire-review-maintenance** (`chmod +x`, shebang, git mode `100755`) — the executor
   invokes those files by shebang, and a `100644` commit aborts the DAG. Keep it minimal and principled. The orchestrator and its skills run
   across millions of diffs, so explain _why_ the behavior is wanted rather than hard-coding
   the example — a rule the model understands generalizes; one that pattern-matches your one
   example does not. In `code-review-orchestrator.yaml`, respect the
   `{% if mode != 'swarm' %}` / `{% else %}` branches: eval runs are `local` (non-swarm), so
   edit the non-swarm branch unless you're deliberately tuning swarm. **If the change is to a
   reviewing skill that lives in the _target_ repo, don't just commit it on a branch** — the
   eval checks out the historical `commit_sha`, which reverts it. Capture the skill edit as a
   `git diff` and pass it to the wrapper via `SKILL_PATCH`, which bakes it into local eval
   commits so the orchestrator's skill restore keeps it (see `references/running.md`).

2. **Run the orchestrator** with the wrapper (Step 3 command) or
   `run_local.py --passes 1` / `--passes 3 --skill-patch <diff>`. One full pipeline pass
   per `--passes` count. The runner appends artifact paths to the local eval log; you
   still LLM-grade `surviving_findings.json` per `references/grading.md`.

3. **Grade** `…/conflict/surviving_findings.json` against the assertions, following
   `references/grading.md`. A _suppress_ assertion passes when no surviving finding
   semantically matches the concern; a _catch_ assertion passes when one does, near the
   right lines. The run passes only if **every** assertion passes.

4. **Record locally, then mark the test with a commit.** Append the run's verdict (pass/fail,
   the relevant surviving findings, counts, run id) to the local run log — do **not** commit
   eval results; they get noisy fast. Mark each test as its own commit with
   `git commit --allow-empty -m "..."`, putting the verdict in the message. Between runs the
   profile is unchanged, so these commits are intentionally empty — they are the audit trail
   that the change held across runs. Only a profile edit adds tracked changes.

5. **Decide:**
   - **Pass** → increment the streak. At **3 consecutive passes**, stop and go to Step 6.
   - **Fail** → reset the streak to 0, analyze _why_ this run failed (re-trace through the
     stages), revise the prompt, and loop. A fresh streak of 3 must follow the most recent
     edit — a pass before your last edit doesn't count.

### Guardrails

- **Keep the orchestrator generic (the cardinal rule).** Never put repo- or domain-specific
  knowledge — a specific framework, class, setting, or convention — into an orchestrator stage
  prompt. It reviews every repo, so a backend-specific rule is dead weight (or actively
  misleading) for frontend/ios/android. If the fix needs that knowledge, it belongs in the
  reviewing skill that owns the domain. Orchestrator-stage edits must be cross-domain
  principles. (A backend-specific grader rule was the first mistake this skill made — don't
  repeat it.)
- **Don't overfit.** If you find yourself adding the example's literal file name, symbol, or
  wording to a prompt, stop and reframe as a general rule — and reconsider whether the
  orchestrator is even the right place (per the rule above, it usually isn't). Overfit prompts
  pass the eval and fail in production.
- **Variance is signal, not noise to re-roll.** If the same prompt flip-flops across runs
  (passes, then fails), the change is too weak — strengthen it. Don't just re-run hoping for
  three lucky passes; that defeats the stability check.
- **Don't gut the good with the bad.** When suppressing noise, confirm the surviving set
  still contains the genuinely useful findings for that diff. A change that drops the noise
  by dropping _everything_ is a regression. If you're unsure what "good" looks like for the
  diff, ask the user.
- **Minimal, reversible edits.** Prefer the smallest prompt change at the most specific
  stage. Sweeping rewrites of a shared gate are hard to reason about and easy to regress.
- **Do not only grow the skill.** Every edge case added dilutes the rules the reviewer
  reads, so prefer rewording or extending an existing rule over a new paragraph, fold in
  or remove text the change makes redundant, and keep the triggering comment's code,
  identifiers and values out of the rule text (they belong in the PR description).

---

## Step 6 — Complete and push

After three consecutive passes, **show the user the final diff and get their go-ahead before
pushing** (the same direction checkpoint as Step 4, now on the proven change). Then push the
branch (in `shared-eng` or the reviewing skill's repo, per what you changed) and report:

- what changed and **why** (the mechanism, not just "fixed the noise"), and which lever it
  touched (stage prompt, reviewing skill, or structure),
- the SHA pair and assertions it was validated against,
- the three passing run ids (from the empty per-run commits) and the local run log.

Do not push before three consecutive passes — an unproven change is exactly what this skill
exists to prevent — and don't push without the user's go-ahead on the final diff.

---

## Self-improvement mode (nightly thumbs-down and weekly low-acceptance sweeps)

The sweep (`faire-agentic-workflows/pr-ops/reviews/scripts/sweep_thumbs_down.py`) hands
this skill one `skills[]` entry from its plan: a `skill_id` and the downvoted `comments[]`.
Nobody is watching, so the human checkpoints change, the lever is restricted, and nothing is
replayed: every comment was already posted and downvoted, so the comments are the evidence.
If they come back after the PR merges, the sweep triggers the skill again.

The weekly sweep (`sweep_low_acceptance.py`, Mondays) uses the same plan shape with
`"signal": "rejected"`: a skill with acceptance of 50% or less last week, at least 20 posts (10 of them judged)
and no `always_review: true` hands over its most recent rejected comments: comments that
were not addressed in the same PR, so they count as rejected (not accepted). That is weaker
evidence than a 👎, so a comment whose PR shows it was right goes in `not_addressed`. The sweep
reads `always_review` from each skill's own repo, and the Improve job checks it again in the
skill's checkout before diagnosis. A PR made only of these comments is requested from `clair-faire` and
`aodanxin` for now, not from downvoters or the owning pod.

- **An open PR absorbs new comments.** `scripts/open_skill_pr.py --check-only
--skill-id <id> --repo <repo>` exits 3 while an improvement PR for the skill is open and
  reports the comments it already covers (hidden markers in its description). When only
  the loop has pushed to it, the run gathers those comments plus the new ones and
  `--update-open` replaces the PR's branch and description with one edit for all of them;
  otherwise the new comments are posted on the PR (`scripts/post_to_open_pr.py`).
- **Input: every downvoted comment.** `scripts/resolve_sweep_entry.py` turns each comment,
  on every PR, into a suppress assertion, attaches the authors' replies and saves each PR's
  diff. One edit must answer all of them; a group of comments the skill cannot fix is listed
  as `not_addressed` with the reason.
- **Lever is the emitting skill only, wherever it is checked out.** Shared skills such as
  `review-logic-correctness` live in `shared-eng/skills/` and are only symlinked into target
  checkouts; a target repo's own skills, including module skills nested under
  `<module>/.agents/skills/`, live in that repo. Either way the diff must stay inside that
  skill's directory. If the fix needs an orchestrator stage prompt rather than the emitting
  skill, record `outcome: blocked` and stop: self-improvement mode edits only that skill's
  directory.
- **Step 4 without a human.** Record the diagnosis, the lever and the comments it does not
  address in `evidence.json` (`open_skill_pr.py --help` lists its keys), then proceed.
- **Step 6 without a human.** `scripts/open_skill_pr.py --skill-id <id> --skill-patch <diff>
--evidence evidence.json` resolves the skill to the checkout that owns it, enforces the
  guardrails above, pushes a `faire-review/improve-<skill>-<date>` branch built from the
  owner's default branch and opens a **draft** PR. With `--reviewers-from-thumbs-down` it
  requests the five engineers with the most 👎 on the comments (falling back to `clair-faire`
  and `aodanxin`) plus the manager of the skill's owning pod when it opens the PR, not when it
  updates one, and names that pod from `metadata.product_area`. The PR stays a draft while autopilot addresses Faire Review's comments;
  its `autopilot-ready-for-review` label makes PR Bot mark it ready for review once Faire
  Review approves its head commit and CI on that commit passes. Its description says the edit was
  not replay-tested and lists every comment. It writes `outcome`, `pr_url` and `branch`
  back into `evidence.json`. Nothing is merged by this loop.

---

## Reference files

- `references/orchestrator-pipeline.md` — the pipeline stages, the artifact each writes, and
  which prompt to edit for which symptom. **Read this during Step 3** to localize the fix.
- `references/grading.md` — the assertion shape and the LLM-judge contract for deciding
  pass/fail. **Read this during Step 5.**
- `references/running.md` — exact run command, runner setup, and artifact paths.

## Scripts

- `scripts/run_local.py` — one-command local driver: GitHub comment URL, Slack permalink,
  or free text → merge-base-corrected eval plan, prerequisite check, eval log under
  `.local/improve-faire-review/`, optional SHA-mode passes. `--dry-run` and `--help`
  included. Does not diagnose, edit, LLM-grade, or push.
- `scripts/resolve_comment.py` — GitHub comment URL(s) → eval plan (SHA pair + parsed findings).
  Applies `git merge-base` when a target checkout is available; `--concern` narrows the
  assertion.
- `scripts/run_orchestrator.sh` — locate the runner, run one SHA-mode `local` pass, print the
  artifact directory and final findings path.
- `scripts/grade_fixture.py` — seed a frozen finding and run `grade_finding` only, A/B across
  prompt refs. Use when the full pipeline does not re-emit the noise.
- `scripts/open_skill_pr.py` — self-improvement Step 6: resolve the skill to its owning checkout,
  lock the proven patch to that skill's directory and open the draft PR. `--check-only`
  exits 3 while one is already open; `--dry-run` prints the plan.
