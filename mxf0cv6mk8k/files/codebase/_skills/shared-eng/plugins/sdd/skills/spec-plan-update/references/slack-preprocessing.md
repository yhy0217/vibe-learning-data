# Slack Pre-Processing

Referenced from [SKILL.md Step 2](../SKILL.md) — runs when `spec.json` has a non-null `spec.slack_channel.id`.

A raw `slack_read_channel(limit=50)` dump is noisy and burns tokens in the Step 3 proposal subagent. Instead, run a lightweight pre-processing pass that turns recent Slack activity into a small, traceable JSON envelope.

---

## 1. Time-based fetch

Determine the lookback floor:

- If `execution-state.json` has a `last_updated_at` timestamp, use that.
- Otherwise default to 14 days ago (UTC).

Then call:

```text
slack_read_channel(channel_id=spec.slack_channel.id, oldest=floor, limit=200)
```

The `oldest` cutoff (not `limit`) is the primary filter — `limit=200` is a backstop. Skip silently and continue with empty Slack context if the call returns no messages or an error.

## 2. Pre-processing subagent

Dispatch one subagent (`Task` tool, `generalPurpose`, readonly) with the raw message list and the spec's `tasks.md` summary. The subagent extracts only signals that can be cited back to specific messages and returns **JSON only** — no prose. Save to:

`.specs/{spec_id}/.local/spec-plan-update/slack-context.json`

### Output contract

```jsonc
{
  "generated_at": "2026-04-28T12:00:00Z",
  "channel_id": "C0123ABCD",
  "since": "2026-04-14T00:00:00Z",
  "decisions": [
    {
      "summary": "Adopt postgres composite index for false_oos lookups",
      "ts": "1714233600.000200",
      "permalink": "https://faire.slack.com/archives/.../p1714233600000200",
      "linked_task_ids": ["P1.DB.1"],
    },
  ],
  "blockers": [
    {
      "summary": "Migration blocked on schema review",
      "ts": "...",
      "permalink": "...",
      "linked_task_ids": ["P1.DB.1"],
    },
  ],
  "scope_changes": [
    {
      "summary": "Drop the export-CSV path; out of scope",
      "ts": "...",
      "permalink": "...",
      "linked_task_ids": ["P2.FE.2"],
    },
  ],
  "referenced_prs": [
    {
      "url": "https://github.com/Faire/backend/pull/9991",
      "ts": "...",
      "permalink": "...",
    },
  ],
}
```

### Subagent rules

- **Time-based filter:** drop messages older than the `since` cutoff before extracting.
- **Thread context:** when a message has `thread_ts` and >=3 replies (or contains a decision keyword like "decide", "agreed", "blocked"), include the threaded reply summaries within the same `decisions` / `blockers` entry.
- **Cite, don't summarize for free:** every entry must include `ts` and `permalink` so the Step 3 subagent can quote evidence.
- **`linked_task_ids` is best-effort:** populate when a message clearly references a task ID or task title; otherwise emit `[]`.
- **No `unrelated` chatter:** the subagent **must not** invent entries from generic standup banter — empty arrays are correct when nothing matches.

## 3. Pass structured JSON to Step 3

The Step 3 proposal subagent reads `slack-context.json` (not the raw message dump) and treats it as supporting evidence per the existing rules in Step 3 ("Using recent Slack messages").

## Error handling

If pre-processing fails (subagent error, malformed JSON), fall back to no Slack context — print a warning but do not block. Slack remains supporting evidence, not a precondition.
