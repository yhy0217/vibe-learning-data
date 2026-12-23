# Setting Rollout Notebook

Build a Datadog notebook that the person rolling out a setting can watch to answer one question fast: **is this rollout safe to continue?**

## Hard prerequisites

Stop and ask the user to fix the situation if either is missing — do not improvise.

- **A Datadog MCP with notebook-write capability must be loaded.** If no tool to create notebooks is available, tell the user to add a Datadog MCP server with write access.
- **A rollout-impact report from [rollout-analysis.md](rollout-analysis.md) (or equivalent) must exist.** Without it, panel choices are guesses. If the user does not have one, offer to run it first.

## Service tag pitfall

Faire services are not tagged in Datadog by their bare service name. The monolith splits across pods like `backend-web` and `backend-worker`; extracted services follow the same pattern (`shipping-web`, `shipping-worker`, etc.). A filter like `service:backend` matches zero documents — and a panel with zero traffic looks identical to a real outage, so the mistake is invisible.

Don't guess at the suffix set. Call `search_datadog_services` with the relevant service-name root (e.g. `name:backend-* OR name:shipping-*`) to enumerate the actual pods that exist, then map each entry point from the report's section 1 to the right one: HTTP/gRPC endpoints to `*-web`, async jobs and queue consumers to `*-worker`. If the report covers multiple entry-point types, the filter must include all of the relevant pods.

## Verify every metric name, tag, facet, and value before using it

A misnamed metric, mis-cased tag value, or broad path substring returns a flat-zero line in Datadog. A flat-zero line looks identical to a healthy rollout — the failure is invisible. In a rollout notebook this is the worst possible bug, so verify each piece against real Datadog data before referencing it. Do not flag values as "guesses to confirm later"; verify them now and embed the verified value.

For every tag, facet, value, and metric name the notebook references, make the appropriate verification call:

- **Metric names** — `search_datadog_metrics` with a one- or two-word `name_filter`. Reports cite metrics by their logical Kotlin name (e.g. `SecretConfigVarsGetSecretMetric`); the real Datadog metric is usually a lowercase dotted form (`faire.secret_config_vars.get_secret`).
- **Metric tag keys and values** — `get_datadog_metric_context` with `include_tag_values:true` and a substring `tag_filter` for the value you expect. Reveals canonical tag key spelling, the full set of values emitted today, and case (Datadog typically lowercases what's UPPER_CASE or CamelCase in Kotlin).
- **Log facets and message substrings** — `search_datadog_logs` with a tight time window and the query you intend to use. Eyeball the returned entries to confirm the facet exists and that the query matches only the traffic you want — substring filters can silently pull in unrelated paths or messages.

Two things the verification calls won't catch on their own:

- **Slash-quoting in metric tag values is fiddly.** For gRPC `rpc_method:/faire.svc.Api/Method`, prefer a wildcard substring (`rpc_method:*method*`) on the lowercased value — usually unique enough, and far easier than escaping the slashes.
- **A value only emitted at >0% rollout won't appear today if production is still 0%.** Verify against the environment where rollout is already non-zero (usually staging, which the FSL config block makes obvious) and note in the cell's markdown that production data appears only after the first flip — otherwise an empty production panel looks like a verification failure.

If a verification call returns no data for a value the panel needs, **do not paper over it with a guess**. Leave a markdown note in the cell explaining what was searched and what was missing, so the operator sees the gap instead of trusting a silently-empty chart.

Verification gates **panel correctness**, not **panel inclusion**. A panel that is structurally required by the report (see "Mirror the report's structure" below) must be in the notebook even if verification surfaces caveats — those caveats go in a markdown note adjacent to the panel, not as a reason to skip.

## Multi-value tag filters: one query per value, not a comma-list

When a panel needs to overlay several specific tag values — typically multiple `resource_name`s in section 1 or multiple `secret_config_key`s in section 3 — **do not** try to OR them in a single metric query. Despite looking syntactically valid, `{service:backend-web,resource_name:a,resource_name:b}` is parsed as AND on the same dimension and silently matches zero documents. The chart renders as a single flat-zero line — the exact failure mode this skill exists to prevent. Adding `by {resource_name}` on top of that AND filter does not save you; the filter has already collapsed the input to nothing.

Instead, write **one query per value** and overlay them as separate formulas in the same widget:

- One entry in `requests[0].queries` per tag value, with a short distinctive `name` (e.g. `create`, `admin_labels`, `retailer_labels`, `chatbot`).
- One entry in `requests[0].formulas` per query, referencing it by `name` and giving it an `alias` (the route or secret key) so the legend reads as a human-readable label rather than `query1`, `query2`.
- `style.palette: "datadog16"` so each line gets a distinct, stable color.
- Drop the `by {resource_name}` — once you've filtered to a single value, group-by is redundant; the alias does the labeling.

For ratio panels (HTTP error rate %), pair each value's `err_<name>` and `total_<name>` queries and write one `100 * err_<name> / total_<name>` formula per endpoint. Yes, this means 8 queries and 4 formulas for a 4-endpoint widget — that is the correct shape.

Wildcards inside `{}` (e.g. `resource_name:post_/api/return-order*`) are a viable shortcut **only when every value you want shares a single prefix**. As soon as one target value sits outside that prefix (a chatbot endpoint mixed in with return-order endpoints, say), the wildcard silently drops it. When in doubt, write one query per value — slightly fatter widget JSON, but each value's signal is independently visible and the legend names match the report's endpoint table verbatim.

## Mirror the report's structure

**The report is the source of truth; the notebook is a translation.** Every item in the report must have a corresponding panel in the notebook. If a section is absent from the report, the notebook has no panels for it — but the converse is also load-bearing: **if a section is present in the report, panels for that section are mandatory**, not optional. The notebook is incomplete until every entry point in section 1, every external call in section 3, and every key log line / RPC counter in section 4 has appropriate coverage. The report-author already decided what matters; the notebook does not get to re-prune that list.

Per-section translation guide:

- **Section 1 — Impacted endpoints** → open with a markdown table listing each entry point (route + caller/role), then **three panels — call rate, error rate, and p95 latency — each overlaying all endpoints with one query per endpoint** (see "Multi-value tag filters" below). N endpoints stay in three widgets total, not 3N. For HTTP error rate, write per-endpoint `err_<name>` and `total_<name>` queries and a formula `100 * err_<name> / total_<name>` with an alias = the route path. The err query is `sum:trace.servlet.request.hits{resource_name:<single_value>,env:production,http.status_code:5*,!http.status_code:503,!http.status_code:521}.as_count()`; the total query is the same with the status filter removed. Only the numerator carries the status filter; 503 and 521 are deploy/load-shed and CDN noise respectively, not regressions. Latency is `p95:trace.servlet.request{resource_name:<single_value>,env:production}` per endpoint (no `.duration` suffix — that form is deprecated; units are seconds). Scope by the correct pod tag (HTTP/gRPC → `*-web`, async/queue → `*-worker`). Find each `resource_name` via `get_datadog_metric_context` with `metric_name:trace.servlet.request.hits` and a substring `tag_filter`; extend `window:2592000` if the endpoint is a low-volume admin path.
- **Section 2 — Database tables** → usually no panel unless the report explicitly calls out a writer-JVM split or DB signal worth watching.
- **Section 3 — External API calls** → one panel per error log line called out in the report, scoped to whichever pods can issue the call. Obviously-related log lines (same failure domain and same stop-rollout interpretation) can share a single panel grouped by `@message` or filename — don't insist on 1:1 panels when one chart conveys the same signal. For routing flags where the caller pod is shifting, group `by service` so you see the hand-off. **Do not also build a separate `query_value` total of the same query** — a timeseries legend already shows totals; a redundant total panel adds noise, not signal. (See the "No redundant panels" rule below.)
- **Section 4 — Key log lines** → one panel per log line the report flags; related lines can share a panel per the section-3 grouping rule. For any gRPC transport subsection in the report, add success + fallback counters for that RPC method, covering all `exception_source` values (typically `rpc_exception` and `circuit_breaker`).
- **Suggested Datadog dashboard** (if present) → if the report's author proposed specific queries, use them rather than re-deriving from scratch.

Open the notebook with a header markdown cell that names the setting, what changes when it flips, and which of the panels below are stop-rollout signals (rising total error sum, RPC fallback rising, 5xx rising on the impacted endpoint, etc.). Close with a markdown rubric table mapping each panel to acceptable vs stop-rollout values — the notebook needs to stay useful when the person watching it is not the one who built it.

## No redundant panels; self-check before returning the URL

**Each panel earns its place by carrying a unique signal.** Two panels that share the same query and differ only by aggregation or grouping (a timeseries plus its own total `query_value`, or "errors by service" plus a near-identical "errors by service and method") collapse into one. The operator can read totals from a timeseries legend.

Before returning the notebook URL, walk through the report section-by-section and confirm:

1. Every entry point in section 1 has its three endpoint panels (call rate, error rate, p95 latency).
2. Every external call / error log line in section 3 has a corresponding panel.
3. Every gRPC counter and key log line in section 4 has a corresponding panel.
4. No two panels in the notebook share the same underlying query.

A missed section is a worse bug than a flat-zero panel with a markdown caveat.

## Building the notebook

Load the widget reference once via `get_widget_reference` for the types you'll use (typically `timeseries`, `query_value`). Markdown cells are `{"type": "markdown", "text": "..."}`. Create the notebook with `type: "runbook"` and `time_span: "4h"` — the user adjusts the window when the rollout actually starts.

Once every tag, value, and facet is verified (see the verification section above), the metrics-vs-logs choice is just about ergonomics: metrics aggregate cheaply and are good for high-volume counters (gRPC transport, secret lookups); logs are better when the signal lives in a specific message string and you want to share the underlying log search with the operator. Either is fine; the prior advice to "prefer logs when a tag value is uncertain" was a workaround for not verifying tags — verify them instead.

Return the notebook URL when done. The verification policy means panels should not contain "guessed" values at all; if any verification call genuinely could not confirm a value (e.g. the rollout has not started anywhere yet, so no production data exists), the cell's own markdown should explain what was searched and what was missing.
