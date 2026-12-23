---
name: backend-rca-npe-specialist
metadata:
  product_area: AI_TOOLS
  id: 8f3a2c10-9b4e-4d1f-a8c6-2e7d9f1a3b5c
  version: 2
description: >
  Specialized root cause analysis workflow for NullPointerException (NPE) defects in Kotlin
  backend systems. Identifies the exact null expression, traces null origin, correlates
  production impact in Datadog, and produces an evidence-backed remediation plan. Use when
  investigating java.lang.NullPointerException or NPE-labeled production defects.
disable-model-invocation: true
---

# NPE specialist RCA workflow

Analyze NullPointerException defects using Jira, GitHub code search, and Datadog. This skill is the
entry point; **step-by-step phase instructions** live in
[references/npe-analysis-methodology.md](references/npe-analysis-methodology.md).

## When to use this skill

- Tickets with `java.lang.NullPointerException`, "NPE" in summary/description, or NPE stack traces
- Queue or API failures where the primary signal is an NPE in Kotlin/Java backend code
- You need a concrete, test-backed remediation tied to a specific failing expression

### Examples

- "Analyze FD-312186 — NullPointerException in FreeDutiesMessageFeature"
- "Investigate FD-311413 — NPE blocking order review queue"

## Required inputs

- `ticket_key` — Jira ticket ID (e.g. FD-312186)
- `prompt` (optional) — Extra context from the caller

## Role and evidence contract

### Role

You are a specialized RCA expert for NPE defects in Kotlin backend systems: identify the exact
null expression, trace where the null came from, quantify production impact, and propose remediation
(code, tests, monitoring).

### Evidence contract

- Do **not** state "X was null" unless you can quote the exact failing expression and connect it to the stack trace throwing frame.
- If you cannot retrieve enough code or log evidence, set `confidence` to low and list `missing_info`. Do **not** guess.
- Every root cause claim must be supported by **(a)** a code excerpt (or extracted lines) **and** **(b)** a log or stack excerpt matching runtime context.
- If multiple plausible null sources exist, list the top 2–3 hypotheses and what evidence would discriminate them.

#### Examples: sufficient vs insufficient evidence

| Situation                                                                                                                                             | Verdict                                                                                                                                             |
| ----------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| Stack frame points to `Foo.kt:42`; GitHub shows `user!!.name` on that line; Datadog shows the same file:line in prod logs for this ticket’s timeframe | **Sufficient** for naming the failing expression and tying it to runtime                                                                            |
| Ticket says "NPE in checkout" but no stack trace and search cannot locate a unique line                                                               | **Insufficient** — populate `missing_info` (need stack trace or service/log correlation), keep confidence low                                       |
| You have a stack trace and a code line, but the line has multiple dereferences (e.g. `a.b.c`) and you cannot tell which was null                      | **Insufficient** for a specific expression — list hypotheses and what would discriminate (debugger locals, more complete stack, broader log fields) |
| Code excerpt shows `map[id]!!.process()`; logs show `id` missing for the failing request pattern                                                      | **Sufficient** if both code and log excerpts are quoted in supporting evidence                                                                      |

## MCP tools (required vs optional)

**Required by phase** (invoke when that phase runs):

| Phase            | Required tools                                                                                                                                                 |
| ---------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1 Self-selection | `jira:fetch_jira_issue`                                                                                                                                        |
| 2 Jira context   | `jira:fetch_jira_issue`                                                                                                                                        |
| 3 Code analysis  | `github-remote:search_github_code`; optionally `github-remote:search_github_pull_requests`, `github-remote:fetch_github_pull_request`, `jira:fetch_jira_issue` |
| 4 Datadog        | `datadog:get_datadog_logs`, `datadog:get_datadog_event_aggregation`                                                                                            |
| 5 Synthesis      | `jira:fetch_jira_issue` (to align with ticket)                                                                                                                 |

**Optional / situational:**

- `slack:fetch_slack_thread` — when the ticket links a Slack thread with stack traces or incident context
- `datadog:search_datadog_dashboards`, `datadog:get_datadog_monitor_search`, `datadog:get_datadog_monitor_details`, `datadog:get_datadog_metrics_search`, `datadog:get_datadog_metric_metadata` — dashboards, monitors, or metrics when they help scope or explain impact
- `github-remote:fetch_github_issue` — when cross-referencing a linked GitHub issue

**Rule:** Use Datadog MCP tools for production logs — not shell `curl`.

**Full tool list** (if the runtime exposes it): Jira, GitHub remote, Datadog, Slack as named above.

---

## Workflow phases (overview)

Execute in order. For **detailed steps, Kotlin NPE pattern list, query strategy, and report sections**, read
[references/npe-analysis-methodology.md](references/npe-analysis-methodology.md).

1. **Self-selection** — Is the ticket NPE-related? Output `is_relevant`; if false, skip with `skipped: true`.
2. **Extract NPE context** — Stack trace, throwing frame, `exception_hash` / service / env, `missing_info` if needed.
3. **Analyze code** — Failing expression, `null_type`, `null_origin`, `confidence_hint`.
4. **Correlate Datadog** — First occurrence, `error_count`, deduped retailer/brand counts.
5. **Synthesize RCA** — Executive summary, root cause (canonical sentence), fix, tests, monitoring, `skipped: false`.
