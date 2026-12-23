---
name: backend-rca-generalist
metadata:
  product_area: AI_TOOLS
  id: acf16c19-da85-4c90-a074-794d15d5b0b2
  version: 4
description: >
  Comprehensive root cause analysis workflow for production defects. Integrates
  Jira ticket analysis with production Datadog log correlation to systematically
  gather evidence, analyze patterns, and generate detailed RCA reports. This is
  a complete, reusable RCA workflow that can be invoked from any agent or workflow.
  Use this generalist skill when no other more specific RCA skills (e.g., domain-specific
  or specialist skills) are suitable for the Jira issue being investigated.
disable-model-invocation: true
---

# Generalist RCA Workflow

Conduct comprehensive root cause analysis for production defects by integrating
Jira ticket analysis with production Datadog log correlation. This skill provides
a complete, structured approach to RCA that systematically gathers evidence,
analyzes patterns, and generates detailed reports.

## When to use this skill

**Primary use case**: Use this generalist skill as a fallback when no other more specific
RCA skills (e.g., domain-specific or specialist skills for shipping, payments, NPE, etc.)
are suitable for the Jira issue being investigated.

This skill is appropriate when you need to:

- Investigate production defects with Jira ticket context
- Correlate Jira issues with production logs and metrics
- Quantify customer impact from production incidents
- Generate evidence-based RCA reports with actionable recommendations
- Analyze system behavior during incident timeframes
- Handle issues that don't fit into specialized RCA workflows

**Examples:**

- "Analyze production defect FD-293258 that's causing payment failures" (when no payment-specific RCA skill exists)
- "Investigate service issues during the 2-4pm window today" (general investigation)
- "RCA for the checkout errors reported by retailers" (when no checkout-specific RCA skill exists)

## Required inputs

- `ticket_key` -- Jira ticket ID (e.g., FD-293258)
- `prompt` (optional) -- extra context from the caller

## Available MCP tools

### Jira Integration

- `jira:fetch_jira_issue` -- fetch full ticket details with comments
- `jira:search_jira_issues` -- search for related/historical issues
- `jira:comment_on_jira_issue` -- post findings back to ticket

### Datadog Integration

- `datadog:get_datadog_logs` -- query production logs
- `datadog:get_datadog_event_aggregation` -- aggregate error patterns and impact
- `datadog:get_datadog_metrics_search` -- retrieve infrastructure/app metrics
- `datadog:get_datadog_monitor_search` -- find monitors and alerts
- `datadog:get_datadog_monitor_details` -- get alert details
- `datadog:search_datadog_dashboards` -- locate relevant dashboards

### GitHub Integration

- `github-remote:fetch_github_issue` -- fetch GitHub issue details
- `github-remote:fetch_github_pull_request` -- fetch PR details
- `github-remote:search_github_pull_requests` -- search for related PRs
- `github-remote:search_github_code` -- search codebase for patterns

### Slack Integration

- `slack:fetch_slack_thread` -- fetch incident discussion threads

### Snowflake Integration

- `snowflake:snowflake_query` -- execute Snowflake SQL queries for entity state and impact analysis

**Important**: Always use Datadog MCP tools instead of curl commands for log analysis.

## Investigation methodology

### Phase 1: Jira Ticket Analysis

**Objective**: Extract structured defect context from Jira ticket and related issues.

#### 1.1 Fetch full ticket details

Call `jira:fetch_jira_issue` with `ticket_key`. Include comments for timeline
reconstruction and context clues.

Extract core ticket data:

| Field          | Description                             |
| -------------- | --------------------------------------- |
| `title`        | Defect summary                          |
| `description`  | Detailed problem description            |
| `reporter`     | Who reported the issue                  |
| `assignee`     | Current owner                           |
| `created_date` | When issue was reported                 |
| `updated_date` | Last modification                       |
| `status`       | Current state (Open, In Progress, etc.) |
| `priority`     | Severity level                          |
| `components`   | Affected system components              |
| `labels`       | Categorization tags                     |
| `environment`  | Production, staging, etc.               |

#### 1.2 Search for related issues

Call `jira:search_jira_issues` to find:

- Linked/related tickets
- Similar historical issues (search for similar keywords in the past 90 days)
- Duplicate issues
- Parent/child relationships

**Important**: JIRA ticket numbers (e.g., FD-293258) do not correspond to GitHub
pull request numbers. They are independent tracking systems.

#### 1.3 Timeline reconstruction

Extract key timestamps from ticket and comments:

- `issue_reported` -- when defect first observed
- `last_working_state` -- when system was last known good
- `reproduction_timeframe` -- when issue can be reproduced
- `deployment_times` -- recent releases around issue timeframe

Timeline sources:

- Ticket creation/update timestamps
- Comments with timestamps
- Linked tickets (duplicates, related issues)
- Deployment history references in ticket

#### 1.4 Error pattern analysis

Extract error information from ticket description and comments:

- `stack_traces` -- Java/Kotlin stack traces
- `error_messages` -- specific error text and codes
- `api_endpoints` -- affected REST endpoints
- `database_queries` -- problematic SQL or DB operations
- `service_dependencies` -- upstream/downstream service issues

Identify patterns:

- Recurring errors across multiple reports
- Component correlation (which services/endpoints affected)
- User impact scope (customer segments, geographic regions)

#### 1.5 Context enrichment

Gather related data:

- `linked_tickets` -- parent, child, duplicate, related issues
- `recent_deployments` -- changes deployed around timeframe
- `similar_historical_issues` -- pattern matching against ticket history
- `affected_customers` -- customer impact scope and details

Integration points:

- Deployment pipeline references
- Monitoring alert links
- Runbook references
- External vendor issues

#### 1.6 Generate Datadog search parameters

Based on ticket analysis, prepare recommended Datadog search parameters:

- `time_ranges` -- incident timeframe and surrounding windows
- `service_names` -- affected services identified in ticket
- `search_terms` -- error messages, stack trace signatures, endpoint paths

### Phase 2: Datadog Log and Metrics Analysis

**Objective**: Correlate production errors with infrastructure metrics and quantify customer impact.

#### 2.1 Query production logs

Use `datadog:get_datadog_logs` to search for relevant error logs within the
identified timeframe.

Search strategy:

- Start with exact error messages from Jira
- Expand to service names and endpoints
- Look for related errors in upstream/downstream services
- Focus on production logs only (EXCLUDE test execution logs)

Use `datadog:get_datadog_event_aggregation` to:

- Count affected retailers using `@session.retailer.token` grouping
- Count affected brands using `@session.brand.token` grouping
- Aggregate error patterns and frequencies
- Identify geographic distribution

#### 2.2 Analyze metrics and events

Use `datadog:get_datadog_metrics_search` to retrieve:

- Infrastructure metrics (CPU, memory, disk, network)
- Application metrics (request rates, error rates, latency)
- Database metrics (query times, connection pools)

Use `datadog:get_datadog_monitor_search` to find:

- Monitors and alerts during the timeframe
- Alert frequency and patterns
- Correlated alerts across services

Use `datadog:search_datadog_dashboards` to locate:

- Service-specific dashboards
- Infrastructure dashboards
- Business metrics dashboards

Correlate metrics with error patterns:

- Spike in errors after deployment
- Resource exhaustion (memory, connections)
- Upstream service degradation
- Database performance issues

#### 2.3 Timeline correlation

Build detailed timeline combining:

- First error occurrence from logs
- Deployment times from Datadog events
- Alert trigger times from monitors
- Customer impact progression
- Recovery/mitigation actions

#### 2.4 Generate shareable Datadog resources

Always provide shareable links for stakeholder access:

**Dashboard links**: Direct URLs to relevant Datadog dashboards filtered by
time ranges and services.

**Log query URLs**: Shareable Datadog log search URLs with specific filters,
timeframes, and grouping. Format:

```text
https://faire.datadoghq.com/logs?query=<encoded_query>&from_ts=<start>&to_ts=<end>
```

**Event aggregation**: Statistical summaries from Datadog:

- Error counts by service
- Affected user counts (retailers, brands)
- Geographic distribution
- Time-series error rate graphs

**Metrics links**: Infrastructure and application performance metrics during
incident timeframes with proper time filters.

**Alert history**: Related Datadog alerts and monitors that triggered during
the incident, with links to alert details.

All Datadog links should be properly formatted for stakeholder access and
ongoing monitoring.

### Phase 3: Snowflake Entity Investigation

**Objective**: Confirm entity state, quantify impact precisely, and reconstruct change history
using Snowflake as the source of truth.

Read and follow `.agents/skills/snowflake-investigation/SKILL.md` for table discovery,
ECL routing, and query templates. For detailed ECL mechanism and query patterns, the
**`entity-change-log`** skill in shared-eng
([`skills/entity-change-log/SKILL.md`](https://github.com/Faire/shared-eng/blob/main/skills/entity-change-log/SKILL.md))
has comprehensive documentation.
If those skills are unavailable, use `snowflake:snowflake_query` directly with these patterns:

- Entity state: `SELECT * FROM ANALYTICS.PRODUCTION.<TABLE> WHERE token = '<token>'`
- Change history: `SELECT * FROM ANALYTICS.KINESIS.ENTITY_CHANGE_LOG WHERE table_name = '<table>' AND entity_id = <id> AND changed_at >= '<start>'`
- Impact count: `SELECT COUNT(*) FROM ANALYTICS.PRODUCTION.<TABLE> WHERE <condition>`

Invoke this phase when:

- Impact quantification needs exact entity counts (not log-based estimates)
- You need to confirm the current state of a specific entity by token or ID
- You need change history on a field (who changed it, when, from what to what)
- You need to verify experiment bucket assignments

Skip this phase if Datadog evidence is already sufficient to establish root cause and impact.

### Phase 4: Pattern Recognition and Root Cause Synthesis

**Objective**: Synthesize findings into evidence-based root cause hypothesis with actionable recommendations.

#### 4.1 Pattern recognition

Analyze collected evidence for patterns:

**Error patterns**:

- Recurring error messages across logs
- Common stack trace signatures
- Correlated errors across services

**Timing patterns**:

- Correlation with deployments
- Time-of-day patterns
- Geographic patterns (timezone-related)
- Load patterns (traffic spikes)

**Cascade patterns**:

- Upstream service failures
- Downstream impact propagation
- Circuit breaker activations
- Retry storms

**Impact patterns**:

- Specific customer segments affected
- Geographic distribution
- Transaction type patterns
- Feature-specific issues

#### 4.2 Root cause hypothesis

Synthesize findings into coherent root cause hypothesis:

1. **Primary cause**: What directly caused the failure
2. **Contributing factors**: What made the system vulnerable
3. **Systemic weaknesses**: What allowed the issue to propagate
4. **Causal chain**: How the issue developed and spread

Validate hypothesis against evidence:

- Does it explain all observed symptoms?
- Is it consistent with timeline?
- Does it account for customer impact pattern?
- Are there alternative explanations?

## Investigation best practices

1. **Exclude Test Data**: Focus only on production logs and metrics, not test execution results
2. **Use MCP Tools**: Always use Datadog MCP tools instead of curl commands for log analysis
3. **Provide Datadog Resources**: Always include direct links to Datadog dashboards, log queries, and metrics for stakeholder access
4. **Evidence-Based Remediation**: Only suggest fixes that are clearly supported by the evidence; avoid speculative solutions
