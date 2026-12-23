---
name: suggest-reviewers
description: >
  Use when asked to suggest reviewers for a pull request, find who should review code changes,
  identify domain experts for a PR, or determine code ownership. Trigger phrases include
  "suggest reviewers", "who should review this PR", "find reviewers", "who owns this code",
  "who knows this area", "recommend reviewers", "assign reviewers". Also use it to pick reviewers to
  request on a PR: it then ends with 2-4 available handles ready for `/request-review @a @b`.
metadata:
  product_area: AI_TOOLS
  id: 35370640-6a6b-4819-8621-4828517818d0
  version: 7
  stability: experimental
---

# Suggest Reviewers

Use this skill to recommend appropriate PR reviewers by combining three signals:

1. **Git blame** — who has recently touched the changed code
2. **Team ownership** — who owns the product area(s) the code belongs to
3. **Recent approvals** — who has recently approved the PR author's other PRs

## When to use

- User asks for reviewer suggestions for a PR or a set of changed files
- User wants to know who owns a particular area of the codebase
- User is unsure who to add as reviewers before submitting a PR
- An agent needs reviewers to request on a PR with `/request-review` (Step 7)

## Prerequisites

- Must be in a git repository
- Either: an open PR number/URL, or an active branch with uncommitted/committed changes to analyze

---

## Workflow

### Step 1: Identify changed files

**If a PR number or URL is provided:**

1. Fetch PR metadata (head SHA, base SHA, head ref name) using the `github-remote:fetch_github_pull_request` MCP tool. Extract `head.sha`, `base.sha`, and `head.ref`.
2. Ensure the PR branch is fetched locally:

   ```bash
   git fetch origin <head_ref>
   ```

3. Compute the diff locally using the three-dot form (matches how GitHub renders the PR):

   ```bash
   git diff <base_sha>...<head_sha>
   ```

   Use this diff for both file discovery and hunk parsing in Step 2.

**If no PR is specified (local branch):**
Run:

```bash
git diff --name-only $(git merge-base HEAD main)..HEAD
```

Fall back to `git diff --name-only HEAD~1..HEAD` if `main` is not available.

If the diff returns 50 or more files, cap analysis at 50 files. Prioritize files in this order:

1. Non-generated files (skip files matching `*_generated.*`, `*.pb.go`, `*.pb.swift`, `auto-generated.*`)
2. Files touched by more lines of change (larger hunks first)
3. Files deeper in the directory tree (more specific = more useful ownership signal)

---

### Step 2: Git blame analysis

For each changed file, run git blame scoped to changed line ranges only — do not blame the entire file.

**Extract changed line ranges from the diff:**

Parse `@@ -old_start,old_count +new_start,new_count @@` hunk headers.
Use the `new_start` and `new_count` values (lines in the new version of the file).

**Run blame for each hunk:**

- **PR mode:** pass the PR head SHA explicitly — do not rely on the sandbox's local HEAD, which may be on `main` and may not contain the PR's changes:

  ```bash
  git blame -L <new_start>,+<new_count> --porcelain <head_sha> -- <file>
  ```

- **Local-branch mode (no PR):** the diff is already computed against `main` (Step 1), so `HEAD` is the correct ref:

  ```bash
  git blame -L <new_start>,+<new_count> --porcelain HEAD -- <file>
  ```

**Aggregate per author:**
For each author email seen in blame output:

- Count total blame lines across all files
- Record which files they appear in
- Record the most recent commit date attributed to them in this blame

**Filter out bots and non-human contributors** (apply before scoring):
Remove entries matching any of these patterns:

- Emails ending in `@users.noreply.github.com`
- Usernames: `faire-samurai`, `dependabot`, `github-actions`, `renovate`
- Any email containing `bot` or `noreply`

**Rank remaining authors:**

Compute a score for each author:

```text
score = (blame_lines × 1.0)
      + (files_touched × 5.0)        # breadth bonus
      + recency_bonus                  # see below
      + approval_bonus                 # +5 per recent-PR approval, capped at +25 (computed in Step 4)
```

Recency bonus:

- Commit within last 30 days → +20
- Commit within last 90 days → +10
- Commit within last 180 days → +5
- Older → +0

Take the top 6 authors by score as blame candidates.

**Apply the PR-author filter after scoring:**

Remove the PR author's email from the ranked list (you cannot review your own PR). If the PR author's email is unknown, skip this filter step.

If the PR author **was** the top-ranked candidate before removal (i.e., their score exceeded all remaining candidates'), include a note in the output:

> _The PR author is also the primary code expert for these files. No other strong reviewer candidate was identified from blame._

This surfaces useful signal to the user rather than silently promoting a low-confidence alternative.

---

### Step 3: Product area ownership

Determine the product area for each changed file using the repo-specific method below. Do not guess — if the method yields no result, mark the file as `UNKNOWN`.

**In the `frontend` repo:**

Use the `faire blame` CLI command with `--format yaml-filepath-mapping` to get machine-readable ownership data for all changed files in a single invocation:

```bash
faire blame --format yaml-filepath-mapping <file1> <file2> ...
```

This outputs a `Record<filePath, { productArea, pod }>` mapping. Files with no attribution emit `PRODUCT_AREA_UNKNOWN` for `productArea` and `FAIRE_POD_UNKNOWN` for `pod`.

**In other repos (backend, iOS, Android, shared-eng, etc.):**

Search the source code of each changed file (and nearby files in the same package/module) for `ProductArea` declarations, such as logger initialization:

```bash
# Example patterns to grep for:
grep -r "ProductArea\." <file_directory> --include="*.kt" -l
grep -r "ProductArea\." <file_directory> --include="*.java" -l
grep -r "productArea:" <file_directory> --include="*.yaml" -l
```

Look for usages like:

- Kotlin/Java: `ProductArea.SOME_AREA` in logger setup, metrics, or class-level constants
- YAML skill frontmatter: `product_area: SOME_AREA`

If you find a consistent `ProductArea` value in the immediate package, use it. If there are multiple conflicting values or none at all, mark as `UNKNOWN`.

**Collect and deduplicate:**

Group files by the product area identified. If more than one product area is found, process each separately and present ownership results per area. `UNKNOWN` files are grouped together and skipped for the ownership lookup step.

**Look up pod membership for each known pod:**

The `yaml-filepath-mapping` output includes a `pod` field for each file. Skip files where `pod` is `FAIRE_POD_UNKNOWN`. For all other pod values, use the pod name directly to look up team members via the `who_is` MCP tool from the dev-portal MCP server:

```text
dev-portal: who_is(pod="<pod name from mapping>")
```

From the response, extract team members (names and/or GitHub handles/emails) who belong to the pod.

If `who_is` returns no results or errors for a given pod, skip ownership for that pod and proceed with blame-only results. Do not block on this failure.

---

### Step 4: Recent approval history

Determine who has recently approved the PR author's other PRs. This surfaces trusted collaborators who may not appear in blame.

**Identify the PR author handle:**

- **PR mode:** pull `user.login` from the PR metadata fetched in Step 1.
- **Local-branch mode:** run:

  ```bash
  gh api user --jq .login
  ```

  If `gh` is unauthenticated or unavailable, skip this step entirely and emit:

  > _Recent-approval signal unavailable — gh CLI not authenticated._

**Fetch the author's recent PRs** (cap at 20, sorted by most recently updated):

`gh search prs` does not accept `--state=all`; omit `--state` to return PRs of any state, or run two queries (open + closed) and merge the results. Recommended approach:

```bash
gh search prs --author=<handle> --repo=<owner/repo> --state=open \
  --limit=20 --sort=updated --json number,createdAt
gh search prs --author=<handle> --repo=<owner/repo> --state=closed \
  --limit=20 --sort=updated --json number,createdAt
```

Combine both result sets, sort by `updatedAt` descending, and take the 20 most recent.

In PR mode, exclude the current PR from the result list.

**Fetch approving reviewers per PR:**

Prefer batching via GraphQL when available to minimize API calls. As a fallback, loop with:

```bash
gh pr view <num> --repo <owner/repo> --json reviews \
  --jq '[.reviews[] | select(.state=="APPROVED") | .author.login] | unique'
```

Deduplicate per PR (a re-review on the same PR counts once).

**Aggregate and filter:**

- Count the number of distinct PRs each reviewer has approved.
- Apply the bot-filter list from Step 2 (emails ending in `@users.noreply.github.com`; usernames `faire-samurai`, `dependabot`, `github-actions`, `renovate`; any email containing `bot` or `noreply`).
- Drop the PR author themselves.

**Threshold and bonus:**

- `approval_count >= 3` → tag the reviewer as **Frequent approver**.
- Compute `approval_bonus = min(approval_count × 5, 25)` and fold it into that reviewer's score from Step 2 before final ranking.
- `approval_count >= 1` (below threshold) → record for rationale enrichment only; no category tag.

---

### Step 5: Cross-reference and categorize

Compare the blame candidate list with the ownership member lists and approval data:

| Category              | Criteria                                                                |
| --------------------- | ----------------------------------------------------------------------- |
| **Strong match**      | Appears in both blame top-6 AND team ownership list                     |
| **Frequent approver** | Approved ≥ 3 of the author's recent PRs (regardless of blame/ownership) |
| **Code expert**       | High blame score but not in any owning team                             |
| **Team owner**        | In owning team but not in blame top-6                                   |

A reviewer may satisfy multiple categories. Show the highest-priority category in the table cell, but include secondary signals in the rationale (e.g. _"Strong match; also approved 3 of your recent PRs"_).

For **Team owner** entries, include at most 2 per product area to keep the list actionable.

---

### Step 6: Output

Present the results as a markdown table followed by a primary recommendation.

**Table format:**

| Reviewer  | Category          | Files / Areas                         | Rationale                                                                     |
| --------- | ----------------- | ------------------------------------- | ----------------------------------------------------------------------------- |
| `@handle` | Strong match      | `path/to/file.kt`, `path/to/other.kt` | Owns Checkout pod; 34 blame lines in changed files (last touched 12 days ago) |
| `@handle` | Frequent approver | (recent collaboration)                | Has approved 4 of your last 20 PRs                                            |
| `@handle` | Code expert       | `backend/…/PaymentService.kt`         | 28 blame lines across 3 files; last changed 45 days ago                       |
| `@handle` | Team owner        | Checkout pod                          | Pod member with no recent blame in changed files                              |

Rationale-string templates for approval data:

- _Has approved {n} of your recent PRs_
- _Approved {n} recent PRs by you; also pod member of {pod}_
- _34 blame lines; approved 4 of your recent PRs_

**Primary recommendation:**

List 2–4 reviewers in priority order:

1. Strong matches first (highest score)
2. Frequent approvers next
3. Code experts next (sorted by score)
4. Team owners last (if no strong matches, approvers, or experts found)

State the recommendation as:

> **Suggested reviewers (in priority order):** @alice, @bob, @carol

If you were asked only for suggestions, stop here. If you were asked to pick reviewers to request on a PR, continue with Step 7.

---

### Step 7: Pick reviewers to request (PR mode)

Turn the Step 6 candidates into handles that can be requested now. Nothing else picks them: PR Bot doesn't suggest or assign reviewers, and `/request-review` needs explicit handles.

**7a. FSR state.** Read the `Fairely specific requirements` check run for the head SHA, and the PR's current review requests:

```bash
gh api "repos/<owner/repo>/commits/<head_sha>/check-runs?check_name=Fairely%20specific%20requirements" \
  --jq '.check_runs[0] | {conclusion, title: .output.title, text: .output.text}'
gh pr view <pr_number> --repo <owner/repo> --json reviewRequests \
  --jq '[.reviewRequests[] | .login // .slug]'
```

The check's `text` is plain prose: one paragraph per unmet requirement, then a PR Bot footer. It has no machine-readable data. Read each paragraph and decide whether it asks for an approval (for example "requires approval from @Faire/payments-eng") or for something else, such as a passing check, a label or a field. Ignore approval requirements that name no one ("at least 1 approval from a human") or name only bots.

Set `fsr_state`:

- `success`: `READY_TO_MERGE`.
- `failure`:
  - No paragraph asks for an approval: `FSR_FAILING` (checks or other requirements block it, not approvals).
  - Some approval paragraph names a user or team that isn't in the review requests, and no named user from that paragraph is requested: `REVIEWERS_NEEDED`.
  - Otherwise: `NEEDS_APPROVAL` (the required approvers are requested but haven't approved).
- Anything else (no check run, `conclusion` still null): null.

Set `fsr_reviewers` to the user logins named in approval paragraphs, minus the PR author and duplicates, and `fsr_teams` to the teams named in the paragraphs that make `fsr_state` `REVIEWERS_NEEDED` (`[]` otherwise, or when `fsr_state` is null). Copy names exactly as the text writes them, without a leading `@`. When `fsr_state` is `REVIEWERS_NEEDED`, add any `fsr_reviewers` not already a candidate, with no category.

**7b. Filter candidates.**

- **Valid handles:** map blame emails to logins (see "Mapping GitHub login to blame email") and drop candidates with no login. Drop any handle that isn't 1-39 letters, digits or hyphens starting with a letter or digit, since PR body text is author-editable. Note each drop and never pass it to a tool or command.
- **Inactive:** call `dev-portal: who_is(github_handle="<handle>")` and drop `active: false`. If there is no record or the tool is unavailable, keep the candidate and note the gap.
- **Overloaded:** count each candidate's pending review requests:

  ```bash
  gh pr list --repo <owner/repo> \
    --search "review-requested:<handle> is:open is:pr archived:false" \
    --json number --limit 50 --jq length
  ```

  Drop anyone with more than 10, except `fsr_reviewers` when `fsr_state` is `REVIEWERS_NEEDED`: the PR can't merge without one of them, so keep them and note their load. If the count can't be read, keep the candidate and note the gap.

**7c. Rank.** Sort by:

1. **FSR:** when `fsr_state` is `REVIEWERS_NEEDED`, `fsr_reviewers` rank first, since the PR can't merge until one of them approves. When it is `NEEDS_APPROVAL`, FSR membership only breaks ties.
2. **Confidence:** Strong match or Frequent approver, then Code expert, then Team owner or FSR-only.
3. **Load:** fewest pending reviews. Step 6 order breaks remaining ties.

**7d. Output.** Take the top 2-4 handles, copied exactly (see "Identifier fidelity"):

> **Reviewers to request:** `/request-review @alice @bob`
> _Dropped: @carol (inactive), @dave (14 pending reviews)._

Name any FSR pick. If `fsr_state` is `REVIEWERS_NEEDED` and the picks don't cover it (no `fsr_reviewers` handle remains because all were inactive or invalid, or `fsr_teams` isn't empty), still output any remaining picks, say they won't fully satisfy FSR, and name any missing teams. Then note that adding the `fsr` label has PR Bot request the approvers the FSR config requires. Don't suggest `/request-review --fsr`: PRs in the FSR v2 rollout don't support it. If one candidate remains, output only that one. If none remain, output no command and say why. Post the command as a PR comment only when asked to request reviews; the caller may append a PR Bot suffix such as `when the build passes`. Never request reviewers through the GitHub API or `gh pr edit --add-reviewer`, because `/request-review` goes through PR Bot, which handles drafts and build gating.

---

## Identifier fidelity

Always preserve github login strings **exactly as it appears in the source** — from PR metadata (`user.login`, `head.user.login`), `git blame` output, GitHub API responses, or the user's prompt.

**Never** paraphrase, lowercase, abbreviate, or autocorrect handles. GitHub logins are opaque case-sensitive identifiers: `Jtupiter` and `jupiter` are different accounts. Copy them character-for-character from the source; do not type them from memory or chain-of-thought recall.

---

## Edge cases

### New files with no blame history

If `git blame` returns no output for a file (the file does not exist at the blamed SHA — i.e., it is new in this PR), fall back to finding the file's creator:

- **PR mode:** `git log --pretty=format:"%ae %aI" -n 1 <head_sha> -- <file>`
- **Local-branch mode:** `git log --pretty=format:"%ae %aI" -n 1 HEAD -- <file>`

This returns the commit that introduced the file. Use that author as the sole blame entry for this file.

Only if the file-level log also returns no output (rare, e.g., the commit is not yet fetched locally), fall back to top committers of the parent directory:

```bash
git log --pretty=format:"%ae %aI" -n 20 -- <parent_directory>/
```

### Large PRs (50+ files)

Apply the file cap from Step 1. Note in your output how many files were analyzed vs. total changed, e.g.:

> _Analyzed 50 of 73 changed files (generated files excluded)._

### Multiple product areas

Show a separate ownership section per product area in the table's "Files / Areas" column. In the recommendation, prefer reviewers who appear as strong matches or experts across _multiple_ areas.

### No `who_is` results

If `who_is` returns nothing for all pods, omit the "Team owner" category entirely and note:

> _Team ownership data unavailable — recommendations based on git blame only._

### PR author in blame results

Remove the PR author from reviewer suggestions after scoring (you cannot review your own PR). If the PR author ranked as the top blame candidate before removal, emit the note described in Step 2 rather than silently promoting a lower-ranked alternative.

If the author's email is unknown, ask the user before proceeding, or omit the filter if they confirm they want all contributors listed.

### Fewer than 3 prior PRs in window

If the author has fewer than 3 PRs in the 20-PR window, skip approval analysis silently — do not emit a warning.

### No approvers cross the threshold

If no reviewer reaches `approval_count >= 3`, omit the "Frequent approver" category entirely from the table and recommendation.

### `gh` CLI unauthenticated or missing

Skip approval analysis and emit the note from Step 4:

> _Recent-approval signal unavailable — gh CLI not authenticated._

### API rate-limit or network error during approval lookup

Degrade gracefully: skip the approval analysis step and emit the unavailable note. Never block or fail the whole skill.

### Mapping GitHub login to blame email

Blame output keys on email; approval output keys on GitHub login. When merging signals for a single reviewer row:

1. Prefer matching via `dev-portal:who_is` results, which often include both the GitHub handle and email for pod members.
2. If no link is available, present the two signals as separate rows rather than force-merging them.
