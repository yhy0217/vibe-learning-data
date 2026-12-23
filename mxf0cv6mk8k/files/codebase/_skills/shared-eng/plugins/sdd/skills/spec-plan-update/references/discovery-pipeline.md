# Full-Context Discovery Pipeline

Referenced from [SKILL.md Step 1.6](../SKILL.md) — runs only when the user picks "Full context" mode.

Skip the prompts below if the agent already has a fresh `candidates.json` (<=7d old) from a previous run.

---

## Preflight: GitHub auth

```bash
gh auth status >/dev/null 2>&1 || { echo "Skip discovery: gh CLI is not authenticated."; }

GH_LOGIN=$(gh api user --jq .login)
```

If `gh` is not authenticated, **do not** stop the skill — print a warning, skip the discovery step, and continue with Fast-mode context. Discovery is supporting evidence, not a precondition.

## Interactive config: window + authors

Follow the [`ask-user-question`](../../ask-user-question/SKILL.md) skill pattern to gather the lookback window and authors. Always include `gh_login` verbatim in option labels so the user can spot mismatches at a glance.

### Q1 — Lookback window

| Option       | Resolves to |
| ------------ | ----------- |
| `1 week`     | `7` days    |
| `2 weeks` \* | `14` days   |
| `4 weeks`    | `28` days   |
| `Custom`     | see below   |

\* default selection.

If the user picks `Custom`, **do not** ask the follow-up via the ask-user-question skill (it is multiple-choice only and provides no free-text input field). Instead, send a normal conversational message asking "How many days back?" and parse the user's plain-text reply as an integer (reject `<= 0`).

### Q2 — Whose activity?

| Option                                 | Resolves to                                                                                          |
| -------------------------------------- | ---------------------------------------------------------------------------------------------------- |
| `Just me ({gh_login})` \*              | `[gh_login]`                                                                                         |
| `Me + teammates ({gh_login} + others)` | `[gh_login, ...others]` — collect the additional handles via a conversational follow-up (see below). |
| `Different account — let me specify`   | `[handle]` — collect the handle via a conversational follow-up (see below).                          |

\* default selection.

**Follow-up handling:** For follow-up input collection, use conversational messages instead of the ask-user-question skill (which only supports multiple-choice). After the user picks `Me + teammates` or `Different account`, send a normal assistant reply asking for the handles:

- `Me + teammates`: "Which other GitHub handles should I include alongside `{gh_login}`? (Comma-separated, no `@` prefix.)"
- `Different account`: "Which GitHub handle should I scan? (No `@` prefix.)"

Parse the user's plain-text reply: split on commas, strip whitespace, drop empties, and de-duplicate against `gh_login` for the teammates case.

### Echo resolved config

Before running discovery, print one line so the user can spot a typo:

```text
Scanning {authors} for PRs in the last {days} days across {repo_count} spec repo(s)...
```

## Run the deterministic prefilter

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/discover-related-prs.py \
  --spec-dir .specs/{spec_id} \
  --days {days} \
  --authors {comma_separated_authors} \
  --deep-scan
```

Behavior (see [`scripts/discover-related-prs.py`](../scripts/discover-related-prs.py) for the full implementation):

- Reads `handoff.json` to derive the unique repo set + path patterns from `code_pointers[].target`.
- For each `(author, repo)` pair, runs `gh search prs` over the lookback window.
- **Always-on noise filters:**
  - Drops any PR whose URL is already present in `execution-state.json` `tasks[*].pr_urls` (dedupe vs. retro-mode coverage).
  - Drops any PR whose title or body looks like an automated bump (`chore: bump`, `Renovate`, `dependabot`, etc.).
- **`--deep-scan`:** fetches review comments, review bodies, and commit messages for each PR that passed the automated filters and folds that text into the keyword-match haystack. On by default in Full mode because the user has already opted into a deeper sweep.
- **Tiered keyword/path filter:**
  - **<= 50 PRs remaining -> no filter.** Every PR is enriched with `files`, `matched_paths`, and `matched_keywords` and emitted as a candidate. `filter_applied = "none"`.
  - **> 50 PRs remaining -> apply filter.** Keep a PR only if **either** signal fires (path overlap with a `code_pointers[].target` prefix, or keyword match against the spec name / task titles). `filter_applied = "keyword_path"`.
  - **Hard cap:** if the filtered set still exceeds **200 PRs**, sort by `updated_at` descending and truncate to 200. `filter_applied = "keyword_path_capped"`, `capped_from` is set to the pre-cap total, and a warning is printed to stderr.

Save the script output to `.specs/{spec_id}/.local/spec-discover-work/prefilter.json`.

When echoing the prefilter result to the user, mention `filter_applied` so they can tell whether everything was forwarded or whether the keyword/path gate trimmed the set. **When `filter_applied == "keyword_path_capped"`, do not silently proceed** — surface the `capped_from` total and offer to narrow the search (`--days 7`, fewer authors, or extra `code_pointers` in the spec) before grading the truncated set.

If `candidates.length == 0`: print "No candidate PRs found in window." and skip straight to Step 2 with no discovery output (no subagent dispatch, no `candidates.json` written).

## Subagent relevance scoring

Dispatch one subagent (`Task` tool, `generalPurpose`, readonly) per batch of up to 10 candidates. The subagent **must** return JSON only — no prose.

**Subagent input:**

```jsonc
{
  "spec": { "spec_id": "...", "name": "..." },
  "plan_baseline": <handoff.json>,
  "candidates": [ <prefilter.json candidate>, ... ]
}
```

**Subagent output contract:**

```jsonc
{
  "scored": [
    {
      "pr_url": "https://github.com/Faire/backend/pull/9991",
      "relevance": "implements_task" | "supports_task" | "tangential" | "unrelated",
      "score": 0.0,
      "linked_task_ids": ["P1.BE.1"],
      "suggested_task": {
        "title": "...",
        "description": "...",
        "code_pointers": [{ "action": "MODIFY", "target": "...", "note": null }],
        "phase_id": 1,
        "group_id": "BE",
        "depends_on": [],
        "repo": "git@github.com:Faire/backend.git"
      },
      "rationale": "1-2 sentences pointing to specific files / PR review hints"
    }
  ]
}
```

Rules:

- `score` is `0.0`–`1.0`.
- `suggested_task` may be `null` when `relevance == unrelated`.
- `suggested_task.code_pointers` must use the same `code_pointer` schema as [`spec-apply/schema/handoff.json`](../../spec-apply/schema/handoff.json) so it slots cleanly into a Step 3 `proposal.json` `add[]` entry.

If a batch fails (malformed JSON, subagent error), warn and continue — partial results are acceptable.

## Filter and write `candidates.json`

Keep only entries with `relevance in {implements_task, supports_task}`. Drop `tangential` and `unrelated` (they would just add noise to the Step 3 proposal subagent's context).

Write to:

`.specs/{spec_id}/.local/spec-discover-work/candidates.json`

```jsonc
{
  "generated_at": "2026-04-26T21:00:00Z",
  "spec_id": "...",
  "window_days": 14,
  "authors": ["dmamujee"],
  "candidates": [ <subagent scored entry>, ... ]
}
```

## Privacy and scope

- The author list defaults to the **invoker only**. Including teammates requires explicit opt-in via the conversational follow-up — there is no implicit team expansion.
- The discovery pipeline never reads diff bodies into the main agent context; the subagent only receives PR metadata + matched paths/keywords from the prefilter, plus the spec's handoff baseline. No raw diffs travel back to the main agent.
