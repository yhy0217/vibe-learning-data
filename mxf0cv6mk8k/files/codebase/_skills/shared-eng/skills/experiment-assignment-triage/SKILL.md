---
name: experiment-assignment-triage
description: >-
  Investigate mismatches between experiment clicks, impressions, assignments,
  rollout, and audience scope. Use when debugging "why are assignments low",
  "clicks vs assignments don't match", banner impression gaps between control
  and treatment, Eppo or settings assignment undercounting, rollout percentage
  questions, or suspected mobile/webview lifecycle loss on experiment-tracked
  flows.
metadata:
  id: d8f00bfd-c359-4ed7-809f-c446cf54fef9
  version: 2
  product_area: AI_TOOLS
---

# Experiment Assignment Triage

Assignment mismatches are often caused by comparing the wrong populations. Check
rollout history, audience scope, client mix, and true assignment surfaces
before calling it a logging bug.

## Preflight

Before querying, pin down:

- the exact setting or XP name
- the audience segment and client platform that matter
- whether you are comparing assignments, clicks, impressions, or all three
- the intended analysis window: ramp start, full rollout, or a custom window
- whether the canonical analytics event family is already known or must be discovered from code

If any preflight item is unknown and cannot be resolved quickly from code or
rollout history, ask the user before running final queries.

If you proceed with a temporary assumption, state it explicitly in the analysis.
Do not silently assume the metric family, audience segment, or time window.

## Tooling Assumptions

- `faire` CLI must be installed and authenticated before querying production setting history.
- Snowflake access must be available before running analytics queries.
- Prefer the configured Snowflake MCP or approved local Snowflake client path for SQL execution.
- If a required tool or auth state is missing, ask the user before attempting re-authentication or environment changes.
- If analytics tooling is unavailable, continue with code-path analysis and clearly state that the data portion is blocked.

## Workflow

1. **Check setting history first**
   - Inspect the production setting history before comparing clicks to assignments.
   - Verify audience restrictions, traffic allocation, gradual rollout stages, and manual overrides.
   - At Faire, prefer `faire api call "/api/setting/history"` for this.

2. **Identify true assignment paths in code**
   - Find where the setting is read and where assignment is explicitly recorded.
   - Distinguish:
     - logging-only surfaces
     - backend read paths
     - frontend `useAssignSetting(...)` or equivalent assignment paths
   - Do not assume every `feature_name` click logs this specific experiment.
   - Note whether control and treatment render the same surfaces on the page.

3. **Build apples-to-apples analytics queries**
   - Match on:
     - the correct date window
     - the correct audience/client scope
     - only surfaces/components that actually assign
     - the correct distinct identifier type (`user`, `retailer`, `session`)
   - At Faire, common sources are:
     - `analytics.kinesis.setting_assignments`
     - `analytics.kinesis.events`

4. **Split shared taxonomies before concluding there is a gap**
   - If control and treatment share the same `feature_name`, do not compare the aggregate row first.
   - Split by:
     - `message_container_definition`
     - `component_type`
     - companion surfaces rendered on the same page
   - Legacy and standardized variants can log under the same `feature_name` but different component types.
   - Read the render path in code and check whether one branch renders an extra companion banner that the other branch skips.

5. **Split the mismatch before diagnosing**
   - Break the gap into:
     - before full rollout
     - after full rollout
     - per surface
     - per client/device class
   - Most "missing assignments" disappear after this split.

6. **Only then investigate real residual gaps**
   - If a residual gap remains after full rollout and scope alignment, inspect the specific click path.
   - Treat these as separate failure classes:
     - assignment never called
     - assignment called but queued asynchronously
     - assignment lost during navigation / `_blank` / webview handoff
     - measurement mismatch from reused logging taxonomy

7. **Reason correctly about React and lifecycle**
   - React unmount does **not** usually stop the rest of the current click handler from running.
   - A more likely bug is:
     - assignment gets queued or throttled
     - page becomes hidden/backgrounded
     - delayed send is lost before it flushes
   - Mobile web and embedded webviews are especially suspicious when `_blank` is involved.

8. **Verify with the smallest useful repro**
   - Use Playwright or a local repro page to separate:
     - "next line never ran"
     - from "async assignment was queued but lost later"
   - For real mobile issues, prefer real-device or production-data validation over desktop-only browser automation.

## Common Failure Modes

- **Rollout illusion**: the experiment was not actually at 100% for the full window.
- **Audience mismatch**: clicks include clients or geos outside the experiment audience.
- **Surface mismatch**: broad PETE `feature_name` traffic includes non-assignment surfaces.
- **Taxonomy collision**: the same `feature_name` row mixes legacy and standardized components.
- **Render-path asymmetry**: one bucket renders an extra companion banner on the same page.
- **Identifier mismatch**: comparing distinct users to retailer-token assignments.
- **Lifecycle loss**: delayed assignment on click plus `_blank`, route change, or webview handoff.

## Reporting Template

Summarize findings in this order:

1. Is the assignment pipeline healthy?
2. What part of the mismatch is expected due to rollout/scope?
3. What residual unexplained gap remains after full rollout?
4. Which surface/client class owns that residual?
5. What is the best current hypothesis?

## Good Final Framing

- "The assignment pipeline is healthy overall."
- "Most of the gap is explained by rollout timing or scope mismatch."
- "A smaller residual issue remains on `<surface>` for `<client class>`."
- "Current best hypothesis is delayed assignment loss during lifecycle changes."

## Examples

- For `faire` history commands and Snowflake query templates, see [references/examples.md](references/examples.md).
