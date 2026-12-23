---
name: depthfirst-linear-tickets
description: Turn the top N findings from a ranked depthfirst CSV (e.g. full_output_ranked.csv) into Linear tickets in the Security team, delegated to Warp, with the owning pod commented on each. Also covers the follow-up lifecycle - triage Warp's RCA (reply `fix it` or close), pick a PR reviewer from Workday, request review on fix PRs. Use for "create tickets for the top issues", "file depthfirst findings in Linear", "comment the owning pod", "fix it / close based on the RCA", "find a reviewer for the PRs".
metadata:
  product_area: SECURITY
  pod: FAIRE_POD_SECURITY
  id: 9314fbf0-1f48-40aa-92ae-d16767182004
  version: 5
---

# depthfirst findings -> Linear tickets -> fix PRs

Steps: 0 preflight (always first); 1-5 file the tickets (select, check owners, dedupe, create, comment the pod); 6-8 follow-up lifecycle, only when asked (act on Warp's RCA, resolve a reviewer, request review).

## Rules

- Do exactly what was requested ("do not post anything to Linear" means read-only). Before the first write (creating tickets, Linear comments or state changes, `gh pr edit`), say what will be written and where, and get confirmation.
- File only in the Security team: the tickets contain exploit details.
- Do not work around a denied permission (another role, another connector, `dangerouslyDisableSandbox`). Report it and let the user decide. If an MCP server says it needs you to sign in again, tell the user to run `/mcp` and wait.
- Deferred tools (Linear, Snowflake OAuth) need `ToolSearch` with `select:<name>` before use.
- In the sandbox, `gh` needs `allowed_domains: ["api.github.com", "github.com"]`.
- Use relative paths. Put scratch files in the session scratchpad.

## Inputs (ask only if not given)

- Ranked findings CSV [`full_output_ranked.csv`], N [10]
- Owners CSV [`top250_owners.csv`], joined on `issue_id`. Optional: without it, infer owners from the backend checkout [`../backend-bazel`] in step 5 and say the pod is inferred.
- Linear: team [Security], assignee [the requesting user], delegate [Warp], priority [2 = High], reference tickets to mirror (e.g. SEC-482, SEC-483)

## 0. Preflight

Only for the steps requested. Run the checks in parallel, read-only, and show one table (service, result, steps affected) before starting.

- **Local files** (steps 1, 2, 5): the ranked CSV (and owners CSV if named) exists; `python3 -I -c "import csv"` works. Backend checkout (step 5, only if owners must be inferred): `git -C <path> log -1` works; report how far behind `origin/main` it is.
- **Linear** (all): `whoami`, `list_teams` shows the target team; `list_issue_statuses` shows which closed state exists; `list_issue_labels` has `Bug`; Warp is visible as `delegate` on an existing ticket (`list_issues` with `fields: ["delegate"]`).
- **GitHub** (7, 8): `gh auth status` and `gh api repos/Faire/backend --jq .full_name`. Step 8 also needs `.permissions` to show `push` or `triage`.
- **Snowflake / Workday** (7): through the `claude.ai Snowflake (Oauth)` connector, `SELECT COUNT(*) FROM analytics.workday.headcount_planning_worker_data WHERE ACTIVE_STATUS = 1`.
- **depthfirst** (6): there is no depthfirst MCP here (`ToolSearch` for `depthfirst`). Without one, depthfirst status cannot be changed; step 6 says so.

If a check fails, say which steps are blocked and which can still run (without Workday access, steps 1-6 and 8 still work, and step 7 can be handed over as one query for the user to run).

## 1. Select the top N issues

The CSVs are tens of MB with multi-megabyte fields: parse with `python3 -I` and `csv.field_size_limit(10**9)`; do not Read the whole file.

- Keep rows where `finding_kind != 'dependencies'` (`code`, `agentic_pentesting`, `secrets` remain). Rows are sorted by `rank`, which counts across all rows including dependencies, so "top N" means the first N rows after filtering, not ranks 1..N.
- Dump the N rows to JSON in the scratchpad and print every populated field used in step 4, plus `issue_id`, `rank`, `confidence`, `weakness`, `endpoint`, `http_method`. `repository` may hold several values separated by `;`: list them all.
- Pentest rows (`agentic_pentesting`) usually have almost no detail. If one matches a code finding (same vuln), fold it into that ticket as a "Related pentest finding" instead of filing a duplicate, and tell the user.

## 2. Check the owners CSV before filing

Read it before creating tickets so its caveats go into the descriptions. Join on `issue_id` and read `status` (`ok`, `CODE_REMOVED`, `NOT_LOCATED`), `pod`, `product_area`, `user_name`, `commit_sha`, `pr_number`, `notes`. Flag before filing:

- `CODE_REMOVED`, or notes saying "likely already remediated": still file if asked, but say so in the ticket and the final summary, and suggest verify-then-close.
- `NOT_LOCATED`, empty `pod`, or no row at all: file the ticket, say the owner is unknown, and ask the user to extend the owners CSV (or accept an inferred pod).
- Stale line numbers or moved paths in `notes`: use the new location in the ticket.

## 3. Dedupe

Search Linear with `list_issues` on the depthfirst `issue_id` first (every ticket links `https://app.depthfirst.com/issues/<issue_id>`), then on the title. On a match, skip it and tell the user which ticket covers it.

## 4. Create the tickets

Fetch one reference ticket with `get_issue` and mirror it. `save_issue` with `team`, `title` = `[depthfirst] <title>`, `assignee`, `delegate: "Warp"`, `priority: 2`, `labels: ["Bug"]`, `description`. Create the first alone and check the response shows the right team, assignee and delegate; then create the rest in parallel.

Description (matches SEC-482/483), with real newlines, not escaped `\n`:

1. 1-3 sentence summary, linking the vulnerable function: `https://github.com/Faire/backend/blob/main/<file_path>#L<start>-L<end>`
2. `## Original report` bullets: Type (`finding_kind`/`weakness`), Severity, Confidence, Repository, First seen (`created_at`), Location (linked, with `function`), depthfirst link `https://app.depthfirst.com/issues/<issue_id>`
3. `## Summary` from `description`
4. `## Details` with `### Impact`, `### Exploit scenario`, `### Reachability` (`reachability_summary`), only the fields that exist
5. `## Remediation` from `repair_details`. If empty, write "depthfirst did not export repair details" and give a short suggested direction. Mark anything you add (e.g. "consider rotating the secret") as your suggestion.

## 5. Comment the owning pod on each ticket

`save_comment` per ticket:

- First line: `Assessed owning pod: <pod>` (bold), plus product area and its source (annotation vs inferred from caller).
- Bullets: introducing commit (linked), PR, author (`user_name` and `github_username` when present; step 7 needs them), moved paths or stale line numbers, related prior fixes, confidence caveats (e.g. no `TagProductArea`, inferred caller chain).
- Last line: `Source: <owners csv> (rank N).`
- `CODE_REMOVED` / already fixed: no pod; give the fixing commit and recommend verify-then-close.
- Owner unknown (step 2): say so and what was tried. If inferring from the backend checkout, label the pod as inferred. Do not use CODEOWNERS: Faire/backend has no module ownership (PR Bot is used).
- No `@mentions` (they notify people); write plain names. The only exception is `@Warp fix it` in step 6.

## 6. Act on Warp's RCA (only when asked)

Warp posts an RCA comment starting `## RCA: ...` and a `Your input needed` comment in its agent thread. Classify each RCA:

- **Still present** (it reproduces with a failing test PR): reply `fix it`.
- **Not an issue / already fixed** (path removed or fixed by an earlier PR): comment why, then close the ticket.

Where to reply:

- Ticket has the thread root "This thread is for an agent session with warp.": `parentId` = that root comment id, body `fix it`.
- No agent thread (creator asked `@warp make a PR`): `parentId` = the RCA comment, body `@Warp fix it`.

Before replying `fix it`, list every open question the RCA asks the user (e.g. "should Security rotate the secret", "maker access or admin-only", "reject users in both brands") and tell the user the reply does not answer them. Warp may pick a default on its own (one fix made a route admin-only unasked), so let the user decide first.

To close, use `Resolved` (the SEC team has no "Done"). Put follow-ups in the closing comment because nothing else tracks them (e.g. "confirm these accounts are internal", "retest the prerelease pentest finding"). depthfirst's own status cannot be changed from here: say so, and name any related pentest finding that still needs closing there.

## 7. Resolve the best PR reviewer (read-only; do not post to Linear)

Per ticket, take author, GitHub username, pod and PR number from the pod comment (step 5). Decide by the age of the introducing commit (commit date of `commit_sha`, or the PR merge date if unavailable):

- **Under a year:** the first active Workday employee among (1) the author, (2) reviewers of the original PR in review order, (3) the pod fallback.
- **A year or more:** the pod fallback.

Pod fallback: Workday pod names are in `POD_ASSIGNMENT_1..3`, in title case (`Brand Onboarding and Activation Team`). Not every ProductArea pod exists in Workday (`FAIRE_POD_DATA_TEAM_FINANCIAL_PRODUCTS` has no members): say which pod you substituted and why. Filter `DEPARTMENT = 'Engineering'`, `ORDER BY JOB_LEVEL DESC, HIRE_DATE ASC` (`L1..L6` strings). Fixes are usually Kotlin backend code, so if the top pick is on a Front End team, offer the best `Engineering, Back End` person from the same query and switch if asked.

Use the `claude.ai Snowflake (Oauth)` connector (`sql_exec_tool`, read-only, one statement per call). `analytics.workday.headcount_planning_worker_data` is not readable through `claude.ai Snowflake (Internal)`.

- Batch all authors in one query: `GIT_HUB_USERNAME ILIKE ANY (...) OR WORKER ILIKE ANY ('%First Last%', ...)`. Many authors have no GitHub username in Workday and names can differ; search on the last name if a query misses someone.
- Terminated authors are common for 2019-2023 code. Then list reviewers in review order, excluding bots (`faire-pr-bot`) and the author: `gh api repos/Faire/backend/pulls/<n>/reviews --paginate --jq '.[] | "\(.user.login) \(.state)"'`, and check each in Workday.
- Flag picks outside Engineering (e.g. a Data Science author) as qualifying but possibly a poor fit.
- Present a table: ticket, title, assignee, category (author / reviewer / pod fallback), Workday status, basis.

## 8. Request review on the fix PRs (only when asked)

Find each fix PR with `get_issue` `fields: ["attachments", "status"]`. Warp attaches the fix (`SEC-NNN ...`) and a closed `[Reproduction] ...` PR that is not for merging: request review on the fix only. A ticket still `In Progress` may not have its final PR yet.

`gh pr view <n> --repo Faire/backend --json state,isDraft,author,reviewRequests`, then `gh pr edit <n> --repo Faire/backend --add-reviewer <login>`, then re-read `reviewRequests` to confirm. The PR author (the requesting user; Warp opens PRs under their account) cannot be a reviewer. Most Warp PRs are drafts, and GitHub may not notify reviewers until they are marked ready: say so.
