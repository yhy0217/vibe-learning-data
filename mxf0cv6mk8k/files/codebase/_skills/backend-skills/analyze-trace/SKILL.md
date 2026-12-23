---
name: analyze-trace
description: >
  Analyze a Datadog APM trace for performance regressions and optimization
  opportunities. Detects N+1 / repeated span sub-graph patterns and
  suspiciously long leaf spans using context-sensitive duration thresholds.
disable-model-invocation: true
metadata:
  id: bdc4c64d-f223-44c8-a3ac-e09386a76b42
  version: 3
  product_area: INFRA
---

# Analyze Trace Skill

## When This Skill Activates

- The user invokes `/analyze-trace <trace-id-or-url> [service-name]`
- `$ARGUMENTS` contains a **hex trace ID** or **full Datadog trace URL**, and optionally a
  **service name** to focus the analysis on (e.g. `search-web`)

## Prerequisites

This skill requires the **official Datadog MCP server** (not Faire's custom one) configured with the `apm` toolset.

If the MCP server is not configured, instruct the user to add it with `claude mcp add`, or to add the
following to `.mcp.json` (project scope) or `~/.claude.json` (user scope). Claude Code does not read MCP
servers from `.claude/settings.local.json`.

```json
{
  "mcpServers": {
    "datadog": {
      "type": "stdio",
      "command": "npx",
      "args": [
        "-y",
        "@anthropic-ai/mcp-remote",
        "--header",
        "DD-API-KEY:${DD_API_KEY}",
        "--header",
        "DD-APPLICATION-KEY:${DD_APP_KEY}",
        "--url",
        "https://faire.datadoghq.com/mcp/sse"
      ],
      "env": {
        "DD_API_KEY": "<your-api-key>",
        "DD_APP_KEY": "<your-app-key>"
      }
    }
  }
}
```

## Step 0: Parse Arguments

Parse `$ARGUMENTS` to extract:

1. **Trace ID** (required):

   - If it looks like a hex string (e.g. `abc123def456`), use it directly
   - If it is a Datadog URL (e.g. `https://faire.datadoghq.com/apm/trace/<trace-id>?...`), extract the trace ID from the URL path
   - If missing or unparsable, ask the user to provide a valid trace ID or URL

2. **Service name** (optional): a second argument like `search-web` or `inference-web`.
   When provided, the analysis focuses on that service and everything it calls downstream.
   When omitted, the full trace is analyzed.

## Step 1: Fetch Trace Data

This skill uses a **two-phase approach**: first fetch a compact collapsed overview, then
selectively expand only the spans that warrant closer inspection. This avoids exhaustive
pagination through potentially tens of thousands of spans.

### 1a. Phase 1 — Collapsed overview

Call `get_datadog_trace` with:

- `only_service_entry_spans: true` — collapses same-service internal chains, drastically
  reducing span count while preserving all cross-service call edges
- `max_tokens: 20000`
- If a **service name was provided**: also pass `include_path: ["service:<name>"]`
  This filters the tree to only spans on the path through that service — i.e. the callers
  of the service (ancestors), the service's own spans, and everything it calls downstream
  (Redis, Elasticsearch, gRPC dependencies, etc.). Unrelated subtrees are excluded.

Paginate this response if `is_truncated: true`, using sequential `start_at` increments of
`displayed_items` per page, until `is_truncated: false`. The collapsed view is compact
enough that this should complete in 1–3 pages for even very large traces.

> **Why `only_service_entry_spans: true`?** A raw trace can contain 10,000–20,000+ spans
> (mostly sub-millisecond framework overhead). The collapsed view reduces this to hundreds
> of meaningful cross-service and cross-layer spans, making analysis tractable.
>
> **About `hidden_child_spans_count`**: When a span has `hidden_child_spans_count: N`, it
> means **N intra-service spans were collapsed** out of its subtree. This is a count of
> **all hidden descendants** (any depth), not just immediate children. A single
> `expand_span_id` call on that span reveals **all N spans at once**, fully structured into
> the correct hierarchy. No recursive expansion is needed.

### 1b. Phase 2 — Repeated-operation census

**Run this in the same message as Phase 2 expansions (below).**

From the Phase 1a results, collect every cross-service resource name that appears **2 or
more times** as a leaf or near-leaf span (e.g. gRPC calls, HTTP calls, DB queries). For
each such resource, fire a `search_datadog_spans` query:

```text
query: trace_id:<trace_id> resource:"<resource_name>"
```

with `max_tokens: 5000`. This returns the **full population** of that span type across the
entire trace — unaffected by tree truncation.

**What to extract from the results:**

- **Total count**: if significantly higher than Phase 1a showed (e.g. 20 vs 5), Phase 1a
  was truncated and there are hidden instances
- **Parent IDs**: group spans by `parent_id` to understand which execution contexts are
  making repeated calls. Multiple spans sharing the same `parent_id` = N+1 within one
  context. Many spans with distinct `parent_id` values = cross-context fan-out.

**Limit scope**: only census resources that are meaningful RPC/DB calls. Skip trivially
repeated infra ops like Redis `GET`/`SET` or single-row SQL — focus on gRPC methods,
HTTP endpoints to internal services, and Elasticsearch queries.

Fire all census queries **in parallel** (same message as Phase 2 expansions, up to 5 combined).

> **Why this works**: `search_datadog_spans` queries the span index directly and always
> returns the full count for a trace, regardless of how large the trace tree is. It is the
> reliable complement to the tree view when truncation may have hidden instances.
>
> **Parent ID caveat**: parent IDs returned may be same-service internal spans not visible
> in the collapsed tree. Cross-reference them against the span IDs revealed in Phase 2
> expansions to identify the enclosing producer or execution context.

### 1c. Phase 2 — Selective expansion

After collecting the full collapsed tree, identify spans that warrant expansion. Expand a
span when **either** condition holds:

- `hidden_child_spans_count >= 10` **AND** `duration_ms >= 50` — large hidden subtrees in
  slow spans are the most likely source of N+1 patterns and long leaf spans
- `hidden_child_spans_count >= 30` regardless of duration — very high counts suggest
  complex internal logic worth inspecting

For each qualifying span, call `get_datadog_trace` with:

- `only_service_entry_spans: true`
- `expand_span_id: <span_id>`
- `max_tokens: 20000`

Fire all qualifying expansions **in parallel** with Phase 1b census queries (single
multi-tool-call message, up to 5 total). Merge the revealed spans into your working span
set; deduplicate by `span_id`.

### 1d. Verify before proceeding

Before moving to Step 2, state explicitly:

- Total unique spans collected (collapsed + expanded)
- Services represented in the collected spans
- Number of spans expanded via `expand_span_id`

**Do NOT fabricate span data. If the trace cannot be fetched, report the error and stop.**

## Step 2: Build the Span Tree

1. Reconstruct the span tree using `parent_id` relationships
2. Identify the **root span** (the span with no parent)
3. For each span, compute:
   - `children`: list of direct child spans
   - `depth`: distance from root
   - `subtree_duration`: sum of durations in the subtree
4. Note the total span count and maximum tree depth

## Step 3: Detect Repeated Sub-graphs (N+1 Pattern)

### 3a. Exclude Parallel Worker / Producer Instances

**Before** grouping children as repeated sub-graphs, filter out spans that are executing
**in parallel** rather than sequentially. Parallel instances are not N+1 — they are
intentional concurrency and cannot be "batched" for savings.

#### Primary signal: Parent duration vs. max child duration

The most reliable parallelism test compares the parent span's duration to the maximum
single child duration within the candidate group:

```text
parallel_ratio = parent_duration / max(child_duration)
```

- **`parallel_ratio < 2.0`** → children ran **in parallel** (parent ≈ slowest child). **Skip — not N+1.**
- **`parallel_ratio ≥ 2.0`** → children are likely **sequential** (parent ≈ sum of children). **Investigate further.**

This works because:

- If 10 children each take 60ms but run concurrently, the parent takes ~60ms (ratio ≈ 1.0)
- If 10 children each take 60ms sequentially, the parent takes ~600ms (ratio ≈ 10)

**Do not rely on timestamp overlap** for parallelism detection — APM timestamps are often
at second granularity and will falsely show all spans as non-overlapping even when they
are truly concurrent.

#### Secondary signals (use to corroborate, not replace)

1. **Indexed resource names**: Spans whose resource names are identical except for a
   numeric index in brackets — e.g. `FooProducer[0].produces`, `FooProducer[1].produces`.
   The `[N]` suffix indicates parallel instances in a DAG-based producer framework.
   If multiple children share the same `[N]`-normalized resource, they are parallel
   instances and should **NOT** be flagged as N+1.
2. **Thread names differing only by numeric suffix**: Spans on threads like
   `producer-thread-1`, `producer-thread-2` are parallel worker threads.

**Important**: When a parent span has many children that are parallel producer instances
(e.g. a `ProducerGraph.produces` span with 50+ indexed producer children), do not flag
the group as N+1. Instead, analyze **within** each individual producer instance for
repeated calls (see Step 3b).

### 3b. Detect Repeated Calls Within a Single Execution Context

Apply this check **recursively at every level of the span tree** — not just at the top
level or within producer spans. N+1 patterns can appear anywhere in the tree.

For each span in the tree:

1. **Group children** by the tuple `(service, operation_name, resource_name)`
   - When normalizing resource names, strip parameter values (e.g. query IDs, keys)
     but **preserve** the structural operation name
2. **Flag groups with 2+ children** that share the same normalized key and are confirmed
   sequential using the signals below (in priority order):
   - **Primary — same thread name**: If all children in the group share the **exact same
     thread name** (identical string, no numeric suffix variation), they are definitively
     sequential — two operations cannot execute concurrently on the same thread. This is
     the most reliable sequential indicator. Flag immediately as N+1.
   - **Secondary — parallel ratio**: Apply `parent_duration / max(child_duration)`. If
     ≥ 2.0, the children are likely sequential (parent ≈ sum of children). If < 2.0, the
     children are likely parallel — skip (not N+1).
3. **Recursive check**: verify that the subtrees of flagged children are also
   structurally identical (same child operation names and counts) — this strengthens
   confidence in the N+1 diagnosis
4. **Compute savings estimate**: `(count - 1) * avg_child_duration` as the approximate
   time saveable by batching

**Real-world example**: A single `MultiModalImageKNNAnchorProducer[0].produces` span
containing 5 sequential calls to `OfflineFeatureStoreService/getFeaturesAsEnums` (each
~20ms) is a genuine N+1 — these 5 RPC calls could be batched into one. In contrast,
5 separate `MultiModalImageKNNQuerySearchResultsProducer[0..4].produces` spans under the
same parent graph are parallel instances and should not be flagged.

### 3c. Detect Repeated Patterns Across Producer Subtrees

When analyzing a producer DAG (identifiable by a parent span like `*ProducerGraph.produces`
with many indexed children), also look for:

1. **Shared data provider calls**: Multiple producers independently calling the same
   `DynamoBackedDataProvider`, `RedisBackedDataProvider`, or other data source. If N
   producers each make the same data provider call, the data could be fetched once and
   shared via a common `@Dependency` producer.
2. **Identical downstream RPCs**: Multiple producer subtrees each making the same RPC
   call (e.g. `OfflineFeatureStoreService/getFeaturesAsEnums`) with different parameters
   that could be batched into a single multi-get call.

**Use Phase 1b census data here**: If the repeated-operation census (Phase 1b) found
many instances of a resource spread across many distinct parent IDs, that is the cross-
producer fan-out pattern. Group the census results by `parent_id`: distinct parents = each
producer makes its own independent call. This is cross-producer redundancy, not intra-
producer N+1. Report the operation name and total count; note that the actual parent
producers may be hidden same-service spans not resolvable without further expansion.

**Verify query uniqueness before flagging**: When multiple spans call the same endpoint
(e.g. `POST /products_read_alias/_search`), do **not** assume they are duplicate queries.
Each Elasticsearch `_search` call may carry a completely different query body. To confirm
duplication, check the nearest ancestor `searchHits` span — its resource or metadata
identifies which query was issued. Only flag as redundant if the ancestor queries are
identical or highly similar.

For these cross-producer patterns, note that the total wall-clock savings depends on
whether the producers are running in parallel (savings = slowest single call, not sum).

### Classification Thresholds

| Repeated Count | Severity                                    |
| -------------- | ------------------------------------------- |
| 3-5            | Low — worth noting                          |
| 6-15           | Medium — likely optimization opportunity    |
| 16+            | High — strong N+1 signal, prioritize fixing |

## Step 4: Detect Long Leaf Spans

Identify all **leaf spans** (spans with zero children in the collected data, and
`hidden_child_spans_count` is 0 or absent) and apply context-sensitive duration thresholds:

| Span Type / Service Pattern                                                                                                                        | Suspicious Threshold | Notes                                   |
| -------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------- | --------------------------------------- |
| Redis, Memcached                                                                                                                                   | >50ms                | Cache calls should be fast              |
| SQL, Hibernate, DB ops                                                                                                                             | >200ms               | May need query optimization or indexing |
| CPU-intensive ops (serialize, parse, render, compute, transform, compress, encrypt, hash, sort, build, generate, format, validate, encode, decode) | >30ms                | Should be near-instant in hot paths     |
| gRPC / HTTP internal calls                                                                                                                         | >500ms               | Investigate downstream latency          |
| Elasticsearch                                                                                                                                      | >500ms               | 100-200ms is typical for ES             |
| Default (anything else)                                                                                                                            | >1s                  | General fallback                        |

**Additional heuristics**:

- Compare each leaf span's duration to its **siblings** — a span 5x slower than its sibling average is suspicious regardless of absolute threshold
- Compare to **parent duration** — a leaf span consuming >80% of its parent's duration is a bottleneck worth highlighting

**Spans to EXCLUDE from leaf span analysis**:

1. **Internal framework container / wrapper spans** — spans that exist purely to label or
   group a single child operation and perform no independent work. These are redundant with
   their child: report the child instead, not the container.

   - Detection: the span has exactly one child, `span.duration ≈ child.duration` (within a
     few ms), and the span name is a framework-level noun (e.g., `searchHits`, `searchHitsPartition`,
     `ExecutorService.submit`, `CompletableFuture.get`) rather than a distinct user-visible operation.
   - `searchHits` / `searchHitsPartition` are canonical examples: they wrap a `POST /_search`
     HTTP call and add no measurable overhead. Only the inner HTTP span is actionable.

2. **Fire-and-forget / async background spans** — if a span's own duration is much smaller
   than one of its child spans (e.g., `searchHitsPartition` at 0.17ms with a 714ms ES child),
   the child is executing asynchronously in the background and is **not on the critical path**.
   Do not report fire-and-forget operations as latency bottlenecks.

   - Detection rule: if `span.duration_ms < 1ms` but a child has `duration_ms > 100ms`, the
     span is a fire-and-forget launcher — skip both the parent and child for leaf analysis.
   - Common fire-and-forget patterns: `waitForFlush`, `InferencePipelineRecorder.*`,
     `searchHitsPartition` dispatching background KNN/ES queries.

3. **Spans whose name contains "wait" but are not blocking** — the word "wait" (e.g.,
   `waitForFlush`, `MGET.wait`, `BatchProcessor.wait`) does NOT indicate CPU-intensive work.
   These spans are async coordination primitives. Do NOT classify them as CPU-intensive ops
   and do NOT apply the 30ms CPU threshold to them. Apply the default >1s threshold instead,
   or skip them if they are fire-and-forget.

## Step 5: Generate Report

Output a structured markdown report with the following sections:

### Trace Summary

- Root service and operation
- Total trace duration
- Services analyzed (note if filtered to a specific service)
- Total span count collected and max depth

### Repeated Sub-graph Findings

For each finding:

- **Parent span**: resource name, span_id — include both so readers can locate the span directly in the Datadog trace UI
- **Repeated pattern**: resource name of repeated children, count
- **Total time in repeated spans**: sum of child durations
- **Estimated savings**: time saveable via batching
- **Recommendation**: one of:
  - **Batch**: combine into a single multi-get / batch call
  - **Deduplicate**: cache results of identical calls
  - **Parallelize**: if sequential, consider concurrent execution

If no repeated sub-graphs are found, state that none were detected.

### Long Leaf Span Findings

For each finding:

- **Span**: service, operation, resource, duration
- **Threshold exceeded**: which threshold applies and by how much
- **Context**: percentage of parent duration, comparison to siblings
- **Recommendation**: one of:
  - **Add caching**: for repeated slow lookups
  - **Optimize query**: for slow SQL/DB operations (suggest EXPLAIN, indexing)
  - **Investigate CPU usage**: for slow compute operations
  - **Check downstream**: for slow gRPC/HTTP calls
  - **Add pagination / limit result set**: for ES queries returning large payloads

If no long leaf spans are found, state that none were detected.

### Overall Assessment

- Summarize the most impactful findings
- Rank recommendations by estimated time savings (highest first)
- Note any caveats (e.g. single trace may not be representative, cold-start effects,
  analysis limited to spans visible in the collapsed view)

## Important Rules

- **Do NOT guess or fabricate span data** — only analyze what was returned by the Datadog MCP tools
- **Use the collapsed view** — always start with `only_service_entry_spans: true`. Never
  attempt exhaustive raw pagination; traces can exceed 20,000 spans and are not fully
  retrievable within context limits.
- **Expand selectively, not exhaustively** — only expand spans meeting the thresholds in
  Step 1c. Expanding every span with any hidden children defeats the purpose of the
  two-phase approach.
- **Census the full population of repeated operations** — Phase 1a's collapsed tree can be
  truncated. Always use `search_datadog_spans` (Phase 1b) to get the authoritative count
  for any resource that appears 2+ times. Do not report N+1 counts based solely on what
  was visible in the collapsed view.
- **`include_path` scopes the entire tree** — when a service name is provided, the
  collapsed view already includes all services that target service calls (Redis, ES, gRPC
  deps, etc.) as descendants. No additional filtering needed.
- **One expand = all descendants** — `expand_span_id` reveals all hidden descendants of
  that span at every depth, not just immediate children. The count in
  `hidden_child_spans_count` is the total across all levels.
- **Parallel is not N+1** — use the following signals in order:
  1. **Same exact thread name** (no numeric variation) → definitively sequential → N+1.
  2. **`[N]`-indexed resource names** or **thread names differing only by numeric suffix**
     → definitively parallel → NOT N+1.
  3. **parallel_ratio** (`parent_duration / max_child_duration`): < 2.0 → likely parallel
     (skip); ≥ 2.0 → likely sequential (investigate).
     Do not rely on timestamp overlap — APM timestamps often lack sub-second precision.
- **Same endpoint ≠ same query** — multiple spans calling the same service endpoint
  (e.g. `POST /_search`) are not necessarily duplicates. Verify by inspecting the nearest
  ancestor `searchHits` span to confirm the queries are identical before flagging as redundant.
- **Container spans are not findings** — framework wrapper spans (e.g. `searchHits`,
  `searchHitsPartition`) that merely group a single child are not actionable. Report the
  actual operation span (e.g. the `POST /_search` HTTP call), not the container.
- **Fire-and-forget is not a bottleneck** — a span whose own duration is <<< its child's
  duration is dispatching work asynchronously. The async work is not on the critical path
  and should not be reported as a latency finding.
- **"wait" ≠ CPU-intensive** — span names containing "wait" (e.g. `waitForFlush`) indicate
  async coordination, not computation. Do not apply the CPU-intensive 30ms threshold to them.
- **Thresholds are guidelines** — always consider relative context (siblings, parent) alongside absolute thresholds
- **One trace is a sample** — remind the user that findings should be validated across multiple traces before making changes
- **Focus on actionable findings** — skip minor issues and prioritize recommendations by impact
