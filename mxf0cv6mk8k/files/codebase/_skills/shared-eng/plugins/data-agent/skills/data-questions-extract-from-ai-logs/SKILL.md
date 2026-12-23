---
name: data-questions-extract-from-ai-logs
description: >-
  Extract data questions from Cursor and Claude Code AI session logs; write monthly briefs under /tmp.
  Usage: /data-questions-extract-from-ai-logs [--after DATE] [--include-harness] [--refresh YYYY-MM]
metadata:
  id: 8f3c2a1b-4d5e-6f7a-9b0c-1d2e3f4a5b6d
  version: 14
  product_area: AI_TOOLS
---

# Data questions extract from AI logs

Harvest data questions from local Cursor + Claude Code session logs. A **Python indexer** handles discovery, filtering, and verbatim prompt capture; the **agent** classifies sessions into a JSON of `{idx, paraphrase}` records; a **render script** turns that into monthly markdown, quoting each question **word-for-word** by pulling `human_prompts[idx]` from the manifest. See [agent_judgment.md](references/agent_judgment.md).

## What gets shared

The report, Notion, `push.sql`, and Snowflake quote a prompt only when it was asked under **`data-agent-ask`**; every other data question keeps its paraphrase, `question_type`, and session metadata, with `question_text` = NULL and the quote replaced by _not quoted_. All prompts and agent-written fields pass through the same `redact()` as `data-agent-share-session-log` (API keys, bearer tokens, JWTs, private keys, `password=…`, `scheme://user:password@host`) before they are stored or hashed.

A prompt is **ask-scoped** from the first prompt in the session where `data-agent-ask` ran, onward:

- **Explicit:** the prompt starts with `/data-agent-ask` (or `/data-agent:data-agent-ask`). A bare `/data-agent-ask` scopes the next prompt.
- **Auto-invoked:** the agent's turn after the prompt reads `data-agent-ask/SKILL.md` or `ASK_PLAYBOOK.md` (a `Read` call, or a shell `cat`/`head`/`tail` with no `>`; an `Edit`, `Write`, `Grep`, `Glob`, or `ls` of them does not count); in Claude Code also a `Skill` call for `data-agent-ask`, an `attributionSkill` of `data-agent-ask`, or the isMeta `Base directory for this skill: …/data-agent-ask` line.

Mentions of the skill in a prompt or in tool output do not count. The context-only `data-agent` skill does not count.

**`${SKILL_DIR}`** — absolute path to this skill directory. On Claude Code, use **`${CLAUDE_SKILL_DIR}`** when `${SKILL_DIR}` is unset.

## Step 1 — Index (script only)

```bash
python3 ${SKILL_DIR}/scripts/index_session_logs.py --after 2026-01-01
```

**Script flags:** `--after DATE`, `--include-harness`.

**Outputs** (`/tmp/data-questions-extract-from-ai-logs/`):

- `manifest.jsonl` — all candidates (one row per session), each with `human_prompts` (verbatim after redaction, in-order prompt list), a parallel `ask_scoped` list, `data_agent_ask`, and `redactions`
- `index_summary.json` — `sessions_scanned`, `candidates`, `organic`, `eval_harness`, `data_agent_ask_sessions`, `redactions`, `months`

**Harness:** default excludes `data-agent-ask` eval runs (first message follows the eval template: `Follow .claude/skills/data-agent-ask`, `EVAL_MODE:`, …). A plain `/data-agent-ask` session is organic. Add `--include-harness` for broader ads coverage; eval rows have `session_kind=eval_harness` and `eval_question` pre-extracted.

## Step 2 — Classify (agent) then render (script)

1. Read `manifest.jsonl` and `index_summary.json`.
2. **Retention:** note oldest transcript mtime on disk (from manifest `timestamp` min). If `--after` predates it, tell the user local logs do not reach that date. For older or off-laptop questions: `data-agent-slack-scan` (Slack), `evals/<domain>/staging/*.jsonl`, or `data-agent-question-harvest`.
3. **Months to process:** group manifest rows by `month`. Skip a month if `YYYY-MM.md` exists unless user passed **`--refresh YYYY-MM`**. Always reprocess the current calendar month.
4. Per month:
   - **Organic** rows — read transcripts in batches of 10–15; for each session record `{session_id, date, session_kind, session_about, data_questions:[{idx, paraphrase, question_type}], data_question_why, decision_informed, outcome}` per [agent_judgment.md](references/agent_judgment.md). **Quote nothing yourself** — `idx` points into the manifest's `human_prompts`; the render step copies the verbatim text. Assign exactly one `question_type` per question from the [Question Types taxonomy](https://app.notion.com/p/38b2efb5c25a80969990c420870712b1) (16 labels, gates applied in order; `needs_human_review` when you can't confidently place it) — only the Snowflake push (Step 5) uses it, render ignores it. Tag noise as `session_kind: noise` with `data_questions: []`.
   - **Eval** rows (when `--include-harness`) — mechanical; quote `eval_question` via `paraphrase` (no transcript reads).
   - Write **`YYYY-MM_classified.json`**, then render the markdown:
     ```bash
     python3 ${SKILL_DIR}/scripts/render_report.py --month YYYY-MM
     ```
     A non-zero exit / `verbatim_warnings > 0` means an `idx` was wrong — fix and re-render.
5. On `--refresh`, merge new eval records onto existing organic records in the classified JSON, then re-render; never overwrite organic sessions.

## Step 3 — Summarize for user

- Transcript date range on disk (oldest / newest from manifest)
- Organic sessions with a real data question
- Eval: unique question count if included
- Paths to `YYYY-MM.md` (and confirm `verbatim_warnings: 0` from the render step)

If organic yield is low and harness was not indexed, offer `--include-harness`.

## Step 4 — Notion

After local reports are written:

1. **Ask the user** whether to push the summary to Notion (**AskQuestion**). Show a short preview of what would be uploaded (organic highlights; eval dedupe count if included). **Do not** call Notion MCP until they approve.
2. Skip the ask only if the user already said **push to notion** (or similar) in this run.
3. On approval: probe `user-notion-official`; if unavailable, show [notion_mcp_setup.md](references/notion_mcp_setup.md).
4. Upsert one row per Faire email (`Name` = `git config user.email`); search DB first, then update or create. See notion_mcp_setup.md.
5. Return the **Notion page URL**; note they can **edit or delete** content there.
6. **Attach Snowflake load SQL when Step 5 was skipped:** if Step 5 returned `mode: skipped`, create a child page under the person's row titled **"▶️ Snowflake load SQL"** with the contents of `sql_fallback` (`push.sql`) in a code block — split across multiple code blocks if large (each `merge` statement is self-contained). A maintainer with write access runs this (Snowsight → _Run All_) to load that person's questions faithfully. Skip this when Step 5 succeeded (`mode: connector`).

## Step 5 — Snowflake (optional, maintainer-loaded)

Load **flagged data questions** (one row per question, with `question_type` and
`session_topic`) into `analytics._temp.data_questions_extract_from_ai_logs` for team-wide
analysis. Same verbatim-by-`idx` join as the render step; `question_text` is NULL unless the
prompt was ask-scoped (see **What gets shared**); **never** transcribe questions yourself.

This step is **best-effort and optional** — it requires local datacli Snowflake auth **and**
write (INSERT/DELETE) access to the table, which most runners will not have. It must **never
block the run**: the report (Step 3) and Notion (Step 4) are the universal outputs.

1. **Ask the user** whether to push to Snowflake (**AskQuestion**) unless they already said so this run.
2. Run the loader:

   ```bash
   uv run --with snowflake-connector-python python ${SKILL_DIR}/scripts/push_to_snowflake.py --all   # or --month YYYY-MM
   ```

   - **Auth:** `datacli snowflake auth` (one-time); connection auto-resolves from `~/.snowflake/connections.toml` (or `--connection NAME`).
   - Parameterized binds → verbatim text (quotes, newlines, embedded SQL) round-trips exactly (no escaping/hand-copying). Idempotent DELETE+INSERT on `question_hash` (`sha256(session_id|question_text)`, or `sha256(session_id|idx=N)` when `question_text` is NULL); re-runs never dupe.
   - The result reports `questions_with_text` next to `questions`.
   - **Fail-soft:** with no auth/write the loader prints `mode: skipped` + a reason, writes a self-contained full-verbatim MERGE to `sql_fallback` (`push.sql`), and **exits 0**. This is expected, not an error.

3. Read the loader's JSON result:
   - `mode: connector` → loaded; confirm `table_count_after` to the user.
   - `mode: skipped` → tell the user Snowflake was skipped (give the reason) and that their questions are still captured in Notion; hand off `sql_fallback` per **Step 4.6** so a maintainer can load them.

**Maintainer-load model:** the team table is refreshed by whoever has write access. Runners
without access still contribute — their `push.sql` is attached to their Notion row (Step 4.6)
and a maintainer runs it (Snowsight → _Run All_, or the MCP). Do **not** load Snowflake from
the Notion digest (it is truncated); `push.sql` is the faithful, self-contained artifact.

> `--print-sql` writes the chunked `.sql` without touching Snowflake (to always produce the
> artifact). Don't hand-execute large MERGEs through the MCP interactively — slow and error-prone at scale.

## Log sources

`~/.cursor/projects/*/agent-transcripts/` and `$CLAUDE_CONFIG_DIR/projects/` (default `~/.claude`).

## Inclusion (indexer)

Candidate when **Snowflake SQL ran**. Harness = markers in **first user message** only. Month = transcript file mtime.
