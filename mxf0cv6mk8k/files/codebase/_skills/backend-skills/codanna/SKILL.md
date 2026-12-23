---
name: codanna
description: Use the Codanna MCP for code intelligence — semantic search, call graphs, impact analysis, and document search. Use when exploring unfamiliar code, tracing dependencies, planning refactors, or answering "where is X used?" questions. Prefer Codanna over grep-based searching for structural code understanding.
paths:
  - "**"
metadata:
  id: 18fe8747-a913-4381-9c06-2ff093605a78
  version: 2
  product_area: SAMURAI
---

# Codanna Code Intelligence

Use Codanna (`codanna-backend` MCP) first for code navigation and symbol lookup.
Prefer it over text search whenever the request is about symbols, call relationships, or impact.

Full documentation: <https://docs.codanna.sh/>

## Tool Selection (Use in this order)

- `find_symbol`: exact symbol lookup when you know the name.
- `search_symbols`: fuzzy symbol lookup when the name is approximate.
- `find_callers`: who calls this symbol.
- `get_calls`: what this symbol calls.
- `analyze_impact`: what may break if this symbol changes.
- `semantic_search_with_context`: natural-language symbol discovery with surrounding context.

## Fallback Guidance

Use `grep`/`glob` only when:

- Codanna does not return relevant results.
- You are searching for non-symbol text (raw strings, comments, config values, docs text, file names).

## Quick Workflow

1. Try `find_symbol` or `search_symbols`.
2. If exploring by intent, use `semantic_search_with_context`.
3. Use returned symbol IDs with `find_callers`, `get_calls`, and `analyze_impact`.
4. Fall back to `grep`/`glob` only if needed.

## Troubleshooting

- MCP unavailable: run `codanna mcp-test`.
- Codanna missing: install with `brew install codanna` (see `README.md` setup).
- Index stale or empty:

```bash
codanna index .
```

- "No results" checks:
  - verify index health with `get_index_info`
  - confirm indexed paths in `.codanna/settings.toml`
  - sanity check with `search_symbols` on a known symbol
