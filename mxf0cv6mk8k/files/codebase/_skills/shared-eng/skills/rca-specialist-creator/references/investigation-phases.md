# Investigation Phase Patterns

Reusable investigation phase templates for RCA specialist skills. Copy and adapt these into your specialist's **Investigation Playbook** section.

---

## Code Change Correlation

Correlates the incident with recent GitHub PRs and Slack deployment announcements.

```markdown
### Phase N: Code Change Correlation

1. Use `slack:slack_search` to find recent deployments in #deploys-production:
   - Search around incident time (±6 hours)
   - Identify which services were deployed
2. Use `github-remote:search_github_pull_requests` to find:
   - PRs merged around the incident time
   - PRs related to the affected area (use investigation leads from ticket analysis)
3. For suspect PRs, use `github-remote:fetch_github_pull_request` to analyze:
   - Changed files and their scope
   - New dependencies introduced
   - Changes to critical code paths
4. Use `github-remote:search_github_code` to find:
   - Patterns mentioned in the ticket
   - Related code in suspected files

**Tools**: `slack:slack_search`, `slack:fetch_slack_thread`, `github-remote:search_github_pull_requests`, `github-remote:fetch_github_pull_request`, `github-remote:search_github_code`

**Outputs**: deployment timestamps, suspect PR numbers, changed files, specific code changes
```

---

## Datadog Metrics Analysis

Queries Datadog for metrics, error rates, and monitor alerts around the incident.

```markdown
### Phase N: Metrics Analysis

1. Use `datadog:get_datadog_monitor_search` to find monitors that fired around the incident time
2. Use `datadog:get_datadog_metrics_search` to find relevant metrics for the affected service
3. Use `datadog:get_datadog_event_aggregation` to count errors by relevant dimensions
4. Use `datadog:search_datadog_dashboards` to find relevant dashboards
5. Compare metrics for:
   - Incident period (from ticket timeline)
   - Baseline period (1–2 weeks before incident)
   - Key percentiles (p50, p75, p95, p99)

**Tools**: `datadog:get_datadog_monitor_search`, `datadog:get_datadog_monitor_details`, `datadog:get_datadog_metrics_search`, `datadog:get_datadog_event_aggregation`, `datadog:search_datadog_dashboards`

**Outputs**: monitors that fired, metrics summary, dashboard links with time filters, error spike details
```

---

## Log Analysis

Searches Datadog logs for errors and patterns around the incident. When the
ticket provides entity identifiers, filter by them before attributing errors
(rca-protocol §2).

```markdown
### Phase N: Log Analysis

1. **Entity correlation (when the ticket provides entity identifiers)**: If the
   ticket includes specific entity identifiers (retailer token, brand token,
   order token, subdomain, store ID, etc.), filter initial log queries by those
   identifiers. If log errors reference a different identifier than the ticket
   provides, search for logs containing both to verify the mapping before
   proceeding. If no entity identifiers are available, filter by service name,
   error text, and time window instead.
2. Use `datadog:get_datadog_logs` to search for:
   - Error messages from the ticket (use exact error text as search terms)
   - Stack traces referencing the suspected service/component
   - Log volume spikes around incident time
   - Always include entity identifier filters from step 1
3. Analyze log patterns:
   - Frequency and timing of errors
   - Common attributes (user IDs, request IDs, geographic regions)
   - Correlated errors in dependent services
4. **Self-verify (rca-protocol §1)**: If analysis reveals a verification step
   (e.g., "does entity X map to entity Y?"), run the query yourself using
   available MCP tools — do not defer to `next_steps`.

**Tools**: `datadog:get_datadog_logs`

**Outputs**: recurring error patterns, error frequency and timing, correlated errors, log query URLs, entity correlation verification results
```

---

## Feature Flag Correlation

Checks for feature flag changes that may correlate with the incident.

```markdown
### Phase N: Feature Flag Analysis

1. Use `slack:slack_search` to find feature flag changes:
   - Search in #deploys-production or flag channels
   - Look for rollouts around incident time (±24 hours)
   - Identify progressive rollout percentages that correlate with impact
2. Use `github-remote:search_github_code` to find flag implementation:
   - Look for feature flag names in code
   - Check for performance-impacting or risky code behind flags

**Tools**: `slack:slack_search`, `slack:fetch_slack_thread`, `github-remote:search_github_code`

**Outputs**: feature flags changed, rollout timeline and percentages, correlation with incident
```

---

## Monitor / Alert Correlation

Investigates Datadog monitors and alerts for context.

```markdown
### Phase N: Monitor Analysis

1. Use `datadog:get_datadog_monitor_search` to find monitors related to:
   - Service name from the ticket
   - Error types mentioned in the ticket
2. Use `datadog:get_datadog_monitor_details` on relevant monitors to get:
   - Alert history and timing
   - Threshold configurations
   - Which conditions triggered alerts

**Tools**: `datadog:get_datadog_monitor_search`, `datadog:get_datadog_monitor_details`

**Outputs**: related monitor IDs, when alerts fired relative to the incident, monitor configurations
```

---

## Tips for Phase Design

- Keep each phase focused on a single data source or question.
- Pass context forward — later phases should reference findings from earlier ones.
- The synthesis phase should always be last and correlate findings across all phases.
- Name exact MCP tools and describe what queries to run — vague instructions produce poor results.
- Include the time window to search (relative to incident time) in each phase that queries temporal data.
- Extract entity identifiers in the ticket analysis phase and pass them to all subsequent phases for filtering (rca-protocol §2).
- Design phases so the agent executes verification steps itself — never suggest the reader runs a query the agent could run (rca-protocol §1).
