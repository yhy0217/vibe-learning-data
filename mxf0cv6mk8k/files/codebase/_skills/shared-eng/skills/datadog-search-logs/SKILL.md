---
name: datadog-search-logs
description: >
  Choose the Datadog log storage tier so searches are complete. Use for log searches
  reaching back more than ~2 days, log counts or completeness claims ("no errors"),
  historical RCA, zero or suspiciously low results, Flex tier / retention questions,
  or shareable Logs Explorer links for older ranges.
metadata:
  product_area: INFRA
  id: "e8f3a2c1-4b5d-4e6f-8a9b-0c1d2e3f4a5b"
  version: 4
---

# Datadog Flex logs (MCP)

Use **`storage_tier: flex_and_indexes`** with Datadog MCP log tools when the window
reaches back more than ~2 days or the answer must be complete. A quick sample from the
last ~2 days can omit `storage_tier`.

## Hot retention

**Hot indexes are complete only for roughly the last 2 days.** Retention varies by
index: some keep ~3 days, others ~7. Nothing is on hot indexes past ~7 days.

A hot-only search (no `storage_tier`) over a window older than ~2 days silently
returns a **partial** result: the indexes with shorter retention are missing, so
counts can be far lower than reality while still being nonzero.

## Rule

Pass **`storage_tier: "flex_and_indexes"`** whenever:

- any part of the window is older than **~2 days (48h)**, or
- completeness matters (counts, trends, or a claim that there are no logs/errors),
  regardless of window.

Omitting `storage_tier` is only fine for windows fully inside the last ~2 days when an
approximate sample is enough.

If the range **spans** recent and older data (e.g. 10 days ago to today), still pass
**`flex_and_indexes`** so the full window is searchable.

## When to use

- `from` / `to` (or relative range) starts **more than ~2 days** before now
- The answer is a count, trend, or "no logs / no errors" claim
- A hot/default search returned **zero or fewer rows than expected**
- User mentions **Flex**, flex tier, historical logs, retention, or "no logs in Datadog"
  for an older period

**Outside this skill:** Sampling recent logs fully inside the last ~2 days where
completeness does not matter. Use default MCP log tools without `storage_tier`.

## MCP calls

**Server id** — Use the configured Datadog MCP server for the session.

**Primary tool:** `search_datadog_logs` with:

```json
{
  "storage_tier": "flex_and_indexes",
  "query": "<Datadog query>",
  "from": "<ISO 8601 or relative>",
  "to": "<ISO 8601 or relative>",
  "telemetry": { "intent": "<why this search>" }
}
```

- **`flex_and_indexes`** — Flex tier plus hot indexes (required for this skill).
- Prefer explicit ISO `from` / `to` for incidents; use `now-30d` only when it matches
  the question.

**Aggregations** — For counts or `GROUP BY`, use `analyze_datadog_logs` with the
**same** `storage_tier`, `from`, `to`, and `filter` when the schema supports
`storage_tier`. Read the descriptor; do not assume parity with every field on
`search_datadog_logs`.

**Zero or low results** — A hot-only undercount is usually nonzero, so a nonzero hot
result is not proof of completeness for windows older than ~2 days. Do not claim
counts or "no logs" from a hot-only call for those windows; re-run with
`flex_and_indexes`. After a correct Flex query, zero rows can mean no matching logs.

## Logs Explorer URLs

Responses often include **`logs_explorer_url`** (exact key may vary).

- Paste the **most relevant** Explorer URL in the reply without being asked.
- Flex URLs typically include `storage=flex_tier` in the query string.
- Prefer **one to three** URLs that support the conclusion, not every pagination page.

## Quick reference

| Situation                                          | `storage_tier`                 |
| -------------------------------------------------- | ------------------------------ |
| Within last ~2 days, approximate sample is enough  | Omit (not this skill)          |
| Any part of range older than ~2 days               | `flex_and_indexes`             |
| Counts, trends, or "no logs/errors" (any window)   | `flex_and_indexes`             |
| Hot/default returned 0 or fewer rows than expected | Re-run with `flex_and_indexes` |
