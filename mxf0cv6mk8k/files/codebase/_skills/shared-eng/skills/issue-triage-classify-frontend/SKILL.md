---
name: issue-triage-classify-frontend
description: >
  Classification rules and investigation methodology for frontend bug tickets (Jira or Linear).
  Use this skill when the ticket involves UI rendering, browser issues, React components,
  mobile web, or client-side errors. Covers classification using PR regression detection
  and Datadog RUM data. No Snowflake queries.
metadata:
  id: 649bcd14-379b-4c78-a9e1-25a3b030b066
  version: 1
  product_area: AI_TOOLS
---

# Frontend Bug Classification

## Classification Categories

**BUG**: UI/rendering issue confirmed by recent code change (PR merged in last 30 days touching the component) or high client-side error rate across multiple users.

**ONE_OFF**: Browser-specific or account-specific rendering issue. Single user report with no recent code changes and no widespread error signal.

**WORKS_AS_INTENDED**: Expected behavior. Patterns: responsive design differences across screen sizes, browser compatibility limitations, A/B test side effects (feature is intentionally different for test group).

**NEEDS_INFO**: Missing browser/OS info, screenshots, console errors, or reproduction steps.

**ASSISTANCE_REQUIRED**: Complex cross-browser issue, accessibility regression, or issue requiring designer input.

## Investigation Methodology

### For UI/rendering issues

1. Search the frontend repo for the component or route:
   `github-remote:search_github_code` for component name, route path, or feature flag
2. Search for recent PRs touching that component -- tiered approach:
   - First: `github-remote:search_github_pull_requests` for the file path, last 7 days
   - If nothing found: widen to last 30 days
   - Stop there -- beyond 30 days, too many PRs match. Let `faire_rca` handle it.
3. Recent PR found -> likely regression -> BUG
4. No recent changes -> likely long-living issue or browser-specific -> NEEDS_INFO or ONE_OFF

The PR search answers: "Was this component recently changed?" -- not "What is the root cause?" Root cause analysis is `faire_rca`'s job.

### For client-side errors

1. Query Datadog for frontend error rates:
   `datadog:get_datadog_logs` for the relevant web-brand or web-retailer service
2. Check Datadog RUM for client-side error spikes or affected user counts
3. High error rate across users -> BUG. Isolated to one session -> ONE_OFF.

**No Snowflake.** Frontend scope is determined by recent code changes, Datadog RUM, and PR history.

## Resolution Playbooks

**ONE_OFF**: Check if browser-specific (user agent in ticket). Post findings as a ticket comment. Tag frontend engineers.

**WORKS_AS_INTENDED**: Check A/B test flags, responsive design specs. Post explanation with links to relevant specs or feature flag configs.

**NEEDS_INFO**: Request: browser + OS version, screenshots, console errors (F12 -> Console), reproduction steps.

## Resilience Rules

**CRITICAL**: If any MCP query (Datadog, GitHub) fails or times out, default classification to BUG. Never classify as ONE_OFF without evidence. False negatives are cheap, false positives are expensive.

**Volume spike**: If search finds 10+ tickets with `auto-triaging` label created in the last 5 minutes for the same pod, add `classification:volume-spike` label and recommend manual review.

## GitHub API Budget

Maximum 3 GitHub API calls per ticket: 1 code search + up to 2 tiered PR searches (7 days, then 30 days). The pr-bot proxy shares rate limits -- don't do open-ended exploration.
