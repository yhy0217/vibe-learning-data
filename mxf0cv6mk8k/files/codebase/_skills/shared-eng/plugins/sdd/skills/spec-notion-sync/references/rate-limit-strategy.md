# Notion Write Rate-Limit, WAF, and Concurrent-Edit Strategy

Apply this for every `notion-create-pages` / `notion-update-page` call made by this skill.

1. **No parallel writes to the same page.** Run Notion writes serially (`create`/`update` one page at a time).
2. **Prefer one full-page update call over many tiny edits.** Avoid repeated `update_content` micro-edits in one session; they can trigger Cloudflare bot/WAF defenses.
   - Preferred command for re-sync: `notion-update-page` with `replace_content` when doing full refreshes.
   - Use `update_content` only when targeted patching is strictly needed.
3. **Avoid SQL-like payload patterns in freeform content.**
   - Do not send generated text that includes multi-line SQL `UPDATE ...` snippets as part of edit instructions.
   - If source content contains heavy SQL blocks, keep them in fenced code blocks and reduce additional transformation churn.
4. **Best-effort local lock per page** before update:
   - lock path: `{spec_dir}/.local/notion/locks/{page_id}.lock`
   - if lock exists and is fresh, wait/retry rather than issuing concurrent updates.
5. **Retry on rate-limit/transient failures** for `notion-create-pages` / `notion-update-page`:
   - max attempts: 4 total
   - backoff: 2s → 4s → 8s (with ±20% jitter)
   - use `sleep` between retries
6. **Re-read before retrying update** when possible:
   - re-fetch comments and prior `# Comments Archive`
   - then retry update so we do not overwrite newer context.
7. **Fail loud after retries** with actionable output:
   - include page URL, attempted command, and retry count
   - keep local comments snapshot path in output for recovery.
8. **Manual fallback guidance when WAF persists:** if retries continue failing with Cloudflare/WAF signals, stop automated retries and instruct user to:
   - perform one manual Notion paste/update, or
   - retry later in a fresh session with fewer sequential updates.

**Known constraints:**

- The Notion MCP handles markdown-to-blocks conversion and pagination internally. Rate limit is commonly ~180 requests/min, but Cloudflare/WAF may block earlier under suspicious/high-frequency edit patterns.
- Inline Notion comments (block-level) are still lost on re-sync due to block ID replacement, but this skill snapshots discussions before update and appends a `# Comments Archive` section (all synced artifacts) plus local JSON backup under `.local/notion/comments/`.
- `tasks.md` is intentionally excluded from sync scope (implementation detail, not stakeholder-facing).
