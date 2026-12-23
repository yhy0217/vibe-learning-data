# Agent judgment loop

The indexer emits manifest rows where Snowflake SQL ran. The agent reads **organic** transcripts and writes a **classified JSON** of per-session records; a render script (`render_report.py`) then produces the `YYYY-MM.md`. Eval harness rows need no transcript reads.

## Verbatim questions — DO NOT transcribe

Each manifest row carries `human_prompts`: the **verbatim, in-order list of every human prompt** in that session (already unwrapped and cleaned). The report quotes the user word-for-word by pulling from this array. **You never type the user's words into the report.** Instead, for each data question you identify, record the integer `idx` of the exact prompt in `human_prompts` that asked it. The render step copies `human_prompts[idx]` verbatim — that is the fidelity guarantee. Getting `idx` wrong produces a loud `⚠️ OUT OF RANGE` marker, so double-check indices against the manifest.

The render and Snowflake steps quote `human_prompts[idx]` only where `ask_scoped[idx]` is true (asked under `data-agent-ask`). For every other question the `paraphrase` is all that leaves the laptop, so write it as a restatement of the data need, not a copy of the prompt, and never include keys, tokens, passwords, or connection strings. Still record an `idx` for every question so counts and `question_type` stay complete.

## Per-session brief (organic)

Read the full transcript at `path` for intent. Use `human_prompts` (not the transcript) to choose `idx` values, so they line up with what the render step will quote.

| Field               | Guidance                                                                                                                                                                                                                                                                                                                                                                |
| ------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `session_id`        | Copy from the manifest **exactly** (the render step joins on it).                                                                                                                                                                                                                                                                                                       |
| `date`              | `YYYY-MM-DD` (from the manifest `timestamp`).                                                                                                                                                                                                                                                                                                                           |
| `session_kind`      | `organic` (default), `noise`, or `eval_harness` (eval template below)                                                                                                                                                                                                                                                                                                   |
| `session_about`     | 1–2 sentences: what the user was trying to accomplish.                                                                                                                                                                                                                                                                                                                  |
| `data_questions`    | List of `{idx, paraphrase, question_type}`, **one per distinct data question** asked in the session. `idx` = position in `human_prompts`; `paraphrase` = your normalized one-line restatement; `question_type` = see below. Empty list `[]` if SQL was incidental or tooling-only. Skip near-duplicate re-asks (e.g. an interrupted prompt sent twice) — quote it once. |
| `data_question_why` | Why that data was needed. Omit when `data_questions` is empty.                                                                                                                                                                                                                                                                                                          |
| `decision_informed` | Choice, next step, or conclusion the data supported. `Unresolved` if none.                                                                                                                                                                                                                                                                                              |
| `outcome`           | `success`, `error`, `unknown`, `none`.                                                                                                                                                                                                                                                                                                                                  |

**Noise** (`session_kind: noise`): Context Usage dump, `/clear`, empty chat → `data_questions: []`. Rendered as one-line bullets, not full brief blocks.

**JTBD:** optional footnote only when helpful; see [jtbd_taxonomy.md](jtbd_taxonomy.md). Do not lead with taxonomy.

### `question_type` (one per question)

Tag each `data_questions` entry with exactly one `question_type` from the 16-label [Question Types taxonomy](https://app.notion.com/p/38b2efb5c25a80969990c420870712b1). Apply the gates in order — domain → bespoke/routine → verifiability → ambiguity → core-mapping by answer shape → `needs_human_review` fallback. **Complexity is not out-of-scope.** Most local-log questions are `core_*`:

- `core_definition` — meaning of a term/metric/table ("what is X")
- `core_mechanics` — how a flow/system works ("how does X happen")
- `core_table_picking` — which table/column/source to use
- `core_single_fact` — one scalar value for an entity + window
- `core_compositional_pull` — a multi-row/multi-column grid
- `core_data_lineage` — where/how a column/metric is built

Ambiguity tiers (`ambiguity_reducible_by_context` / `_by_clarification` / `_irreducible_intent_scope`) and out-of-scope tiers (`oos_judgment_or_intent`, `oos_bespoke_one_off_investigation`, `oos_out_of_domain`, `oos_decaying_ground_truth_no_rederivation`, `oos_descriptive_diagnostic_analysis`, `oos_statistical_causal_analysis`) round out the 16. Only the Snowflake push (SKILL.md Step 5) consumes `question_type`; the render step ignores it, so a best-effort label never blocks the report.

### Examples

**Consumer metric ask** (manifest `human_prompts[2]` = "what workday table has the whole org"):

```json
{
  "session_id": "…",
  "date": "2026-06-10",
  "session_kind": "organic",
  "session_about": "Fix Mode headcount report that only included engineers.",
  "data_questions": [
    {
      "idx": 2,
      "paraphrase": "What Workday source covers the full org with org unit name?",
      "question_type": "core_table_picking"
    }
  ],
  "data_question_why": "Needed wider source than workday.engineers before editing the query.",
  "decision_informed": "Snapshot Mode query, rewrite to full-org employee dimension.",
  "outcome": "success"
}
```

**Multi-question session** — list each distinct ask with its own `idx`:

```json
{
  "session_id": "…",
  "date": "2026-06-23",
  "session_kind": "organic",
  "session_about": "campaign_spend_daily schema + how ROAS/eROAS are computed in Mode.",
  "data_questions": [
    {
      "idx": 0,
      "paraphrase": "What is in ads.campaign_spend_daily?",
      "question_type": "core_definition"
    },
    {
      "idx": 5,
      "paraphrase": "How are ROAS and CPC calculated in the dashboard?",
      "question_type": "core_data_lineage"
    }
  ],
  "data_question_why": "Reconcile dashboard metrics against source tables.",
  "decision_informed": "Capped spend from snapshots table; ROAS/CPC are Mode calc fields.",
  "outcome": "success"
}
```

**Platform work, incidental SQL:**

```json
{
  "session_id": "…",
  "date": "2026-06-02",
  "session_kind": "organic",
  "session_about": "Build snowflake-query skill to replace Snowflake MCP locally.",
  "data_questions": [],
  "decision_informed": "Proceed with skill scaffold using snowflake_query.py.",
  "outcome": "none"
}
```

## Eval harness (mechanical — no transcript reads)

For each manifest row with `session_kind: eval_harness` and `eval_question` set:

For eval rows, the `eval_question` is already verbatim in the manifest, so quote it directly via the `paraphrase` field (no `idx` needed — these aren't organic prompts):

```json
{
  "session_id": "<from manifest>",
  "date": "<timestamp[:10]>",
  "session_kind": "eval_harness",
  "session_about": "data-agent-ask eval run (<eval_domain or ads> domain)",
  "data_questions": [{ "idx": null, "paraphrase": "<eval_question>" }],
  "outcome": "unknown"
}
```

Skip eval rows without `eval_question`. The render step dedups eval rows into a `(Nx) question` list.

## Output: classified JSON, then render

Write **`/tmp/data-questions-extract-from-ai-logs/YYYY-MM_classified.json`** (schema below), then run the render script — do **not** hand-write the `.md`:

```bash
python3 ${SKILL_DIR}/scripts/render_report.py --month YYYY-MM
```

It reads `manifest.jsonl` + `YYYY-MM_classified.json`, pulls each quote verbatim by `idx`, and writes `YYYY-MM.md`. A non-zero exit / `verbatim_warnings > 0` means an `idx` was wrong — fix it and re-render.

```json
{
  "month": "YYYY-MM",
  "partial_month": true,
  "generated_at": "<ISO UTC>",
  "sessions": [
    {
      "session_id": "…",
      "date": "YYYY-MM-DD",
      "session_kind": "organic",
      "session_about": "…",
      "data_questions": [
        { "idx": 0, "paraphrase": "…", "question_type": "core_definition" }
      ],
      "data_question_why": "…",
      "decision_informed": "…",
      "outcome": "success"
    }
  ]
}
```

## Merge on refresh

When re-running with `--include-harness` or `--refresh`:

1. Load existing `YYYY-MM_classified.json` if present; keep all `session_kind` ≠ `eval_harness`.
2. Append fresh eval records from the new manifest.
3. Re-render `YYYY-MM.md`. **Never** replace organic records with eval-only output.

## Which months to process

From `manifest.jsonl`, group by `month`. Process a month when:

- `YYYY-MM.md` does not exist, **or**
- month is the current calendar month, **or**
- user passed `--refresh YYYY-MM`

## Batching

Process **10–15** organic manifest rows per batch.

## Rendered report shape (produced by render_report.py)

```markdown
### 1. YYYY-MM-DD — <short title>

- **Asked (verbatim):**
  > <human_prompts[idx]> # word-for-word, pulled by the render step
- **Data question (normalized):** <paraphrase> · <paraphrase>
- **What it was about:** …
- **Why that data:** …
- **Decision informed:** …
- **SQL outcome:** success
```

For eval, prefer the **deduped list** over 100+ identical brief blocks unless the user asks for full detail.

Update `_index.md` with a one-row table per month processed.
