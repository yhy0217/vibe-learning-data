# Production Issue Settings Analysis

This skill helps investigate production incidents by identifying settings (feature flag) rollouts that occurred during the incident timeframe and analyzing whether code changes controlled by those settings could have caused the reported issues.

## When to use this skill

Use this skill when:

- Investigating a production incident, regression, or outage
- A user reports unexpected behavior that started at a specific time
- You need to understand what settings changed during a time window
- Performing RCA (root cause analysis) where settings might be involved
- The user asks about feature flag rollouts or setting changes

## Input Requirements

**Required:**

1. **Time window** (one of the following):

   - **Exact regression start time (PREFERRED)**: Precise moment when the issue began
     - Examples: "March 25 at 8:50 AM EST", "today at 14:23 UTC", "2026-03-20T14:00:00Z"
     - Searches ±10 minutes around this time initially (expands to ±1.5 hours if no results)
     - **Most effective:** Settings regressions typically manifest quickly, though effects may be delayed by caching or gradual traffic ramp-up
     - **If user provides broad range, ask for exact start time first**
   - **Broad time range (FALLBACK)**: Start and end times of the incident
     - Examples: "2pm-4pm today", "March 20 14:00 to 16:30"
     - Use only if exact regression start time is unavailable
     - Returns more results, harder to identify culprit

2. **Problem description**: What's broken or regressing
   - Examples: "checkout failing with 500 errors", "search returning empty results", "slow API responses"

## Workflow

Follow these steps in order:

**IMPORTANT:** Finding zero settings is a valid and valuable outcome. Many production incidents are not caused by settings changes. After searching ±1.5 hours, stop and present the "no settings found" result.

**Timezone Conversion**: Datadog returns UTC timestamps (suffix `Z`). When user provides local time:

- **US DST transitions** (all US timezones follow the same schedule):

  - **Spring forward**: 2nd Sunday in March at 2:00 AM (standard → daylight time)
  - **Fall back**: 1st Sunday in November at 2:00 AM (daylight → standard time)
  - Work out the transition dates for the incident's year from these rules.

- **Auto-detect and correct Standard/Daylight time** (an off-by-one-hour window misses the change):

  1. **Check the date provided** by the user (e.g., "March 10")
  2. **Determine if date falls in daylight or standard time** using the DST rules above, and state the transition date you computed for that year
  3. **If user says EST/PST/MST/CST but date is in daylight period:**
     - Users commonly say "EST" when they mean "EDT" (same for PST/PDT, MST/MDT, CST/CDT)
     - **AUTOMATICALLY use the daylight time offset** (EDT/PDT/MDT/CDT)
     - Example: User says "March 10, 2026 at 10:40 AM EST" → DST began March 8, 2026 → **Use EDT, not EST**
  4. **If user says EDT/PDT/MDT/CDT but date is in standard period:**
     - **AUTOMATICALLY use the standard time offset** (EST/PST/MST/CST)
  5. **State your correction clearly** in the output so user can verify:
     - ✓ "DST began March 8, 2026, so March 10, 2026 is EDT: 10:40 AM EDT + 4 hours = 14:40 UTC"
     - ✗ "10:40 AM EST + 5 hours = 15:40 UTC" (WRONG - this creates a ±1 hour error!)

- **UTC offsets** (add to local time to get UTC):

  - **Daylight time:** PDT +7, MDT +6, CDT +5, EDT +4
  - **Standard time:** PST +8, MST +7, CST +6, EST +5

- **If truly unsure** (ambiguous date or unfamiliar timezone): Ask user to provide UTC directly
- **Always state your conversion** in your response so user can verify (e.g., "March 10, 2026 is in daylight time, so 10:24 AM EDT + 4 hours = 14:24 UTC")
- Query Datadog with UTC

### Step 1: Query Datadog for Settings Changes

Use the Datadog MCP to find all settings changes within the specified time window.

### Search both standard and flex logs

- **Always set `storage_tier: "flex_and_indexes"`** when querying Datadog logs
- This ensures you search both hot (standard) and flex storage tiers
- Settings changes may be stored in either tier depending on age and indexing
- Missing flex logs can cause you to miss critical setting changes
- **Note:** Log retention is 30 days - incidents older than this cannot be analyzed with this skill

**Query - backend-web (Slack notifications with percentages):**

```text
service:backend-web env:production SlackMessageJob "changed in"
```

**Required parameter:**

- `storage_tier: "flex_and_indexes"` - Search both hot and flex storage

**Search Window Strategy:**

- **Initial search:** ±10 minutes around the regression time
- **If no settings found:** Expand to **±1.5 hours** around the regression time (ONE TIME ONLY)
- **Maximum window:** ±1.5 hours. Zero settings in that window is the answer, not a reason to widen it
- This handles edge cases like timezone conversion errors (EST/EDT confusion) and settings with delayed effects
- Always inform the user when expanding the search window

Parse the `message` field for each log entry:

- Setting name
- Percentage values (e.g., "0%", "50%")
- Treatment/control assignments (e.g., "→ true", "→ false")
- **Who applied it** - Look for patterns like:
  - `FSL applied by user_name on <PR URL>` - Human-initiated change
  - `FSL applied by DataDog Monitor from service X named [...]` - **Auto-rollback by error monitor**

### Filter out auto-rollbacks for analysis

- **FILTER OUT any setting change where the message contains "DataDog Monitor" or similar automated rollback indicators**
- These are the system's RESPONSE to the incident, not the CAUSE
- Only analyze settings that were intentionally rolled out by humans during the time window
- Example of what to filter:

  ```text
  FSL applied by `DataDog Monitor from service search-web named [[Triggered] [🇺🇸US-EAST-1] [search] Error rate monitor]`
  ```

- **However, MENTION these rolled-back settings separately in your output** - It's valuable to know if a setting was auto-rolled back, as this indicates the system attempted to mitigate the issue but may not have succeeded

After filtering, you should have a list of settings that were **intentionally changed** during the incident window, plus a separate list of settings that were **auto-rolled back**.

**Important:** When presenting PR numbers in the output, always format them as clickable GitHub links:

- Extract the full PR URL from Slack messages (format: `<https://github.com/Faire/{repo}/pull/{number}|PR #{number}>`)
- Parse the repo name (e.g., `backend`, `frontend`) and PR number
- Format as markdown: `[#{number}](https://github.com/Faire/{repo}/pull/{number})`
- Example: `[#239863](https://github.com/Faire/backend/pull/239863)` or `[Frontend #52685](https://github.com/Faire/frontend/pull/52685)`

### Step 2: Trace Code Usage for Each Setting

For each setting found in the time window:

1. **Find all usages in the codebase** - Settings can be used in multiple patterns:

   - `settings.get(SETTING_NAME)`
   - `settings.get(identifier, SETTING_NAME)`
   - `settings.getAndRecordAssignment(identifier, SETTING_NAME)`
   - `settings.batchRead(identifiers, SETTING_NAME)`
   - `settings.selectBucket(SETTING_NAME, identifier)`

   Use Grep to search for the setting name and related patterns in `*.kt` files.

2. **Understand what the setting controls** - For each usage:

   - Read the surrounding code to understand what behavior the setting gates
   - Identify what changes when the setting is enabled vs disabled
   - Look for conditional logic, new code paths, algorithm changes, or feature toggles
   - Pay attention to error handling differences, API calls, database queries, or external service interactions

3. **Trace the impact** - Follow the code path to understand:
   - What services or components are affected
   - What user-facing features change
   - What backend logic or business rules are modified

### Step 3: Analyze Relevance to the Incident

For each setting, quickly evaluate whether it could be related to the reported issue:

- Does the code path relate to the symptoms?
- Did the setting roll out during the incident window?
- Are there obvious code concerns (risky changes, new code paths)?

**Keep analysis lightweight:** Focus on code review only. Don't search Datadog for logs/traces. Don't force connections. Let incident responders validate with metrics.

### Step 4: Rank and Present Findings

Rank settings by:

1. **User-provided keyword matches** (HIGHEST PRIORITY)

   - **If the user mentions specific features** (e.g., "trends", "insider", "search", "checkout"), **heavily weight settings with matching names**
   - Example: User says "I think it's related to trends" → `TRENDS_HUB_251202` should be ranked highest
   - Keyword matches are the strongest signal - don't dismiss them even if timing seems slightly off
   - Settings with direct keyword matches trump timing or other factors

2. **Timing alignment** (rolled out close to regression start)

   - **BIAS TOWARDS SETTINGS ROLLED OUT BEFORE THE REGRESSION** - Settings that appear in the logs before the regression time are more likely to be the cause
   - **DO NOT completely ignore settings rolled out after** - Due to timezone conversion errors (especially ±1 hour DST issues), a setting might appear to be rolled out slightly AFTER the regression in the logs, but was actually deployed BEFORE
   - When ranking, prioritize settings that rolled out within 30 minutes BEFORE the regression over those that rolled out after
   - If a setting appears to roll out 5-60 minutes AFTER the regression, still consider it as a candidate (mark as "Possible - verify timestamp") since it could be a timezone conversion error
   - Settings rolled out >60 minutes after the regression are less likely to be the cause (but still include if code is highly relevant)
   - **Even a 1-hour gap is suspicious** - settings effects can be delayed by caching, gradual rollouts, or lazy initialization

3. **Code path relevance** (affects the problem area)

   - Does the code path relate to the symptoms?
   - Backend settings more likely to cause backend errors (avoid over-weighting FE\_ prefixed settings)

4. **Rollout percentage correlation** (matches % of affected users/requests)

5. **Code quality concerns** (bugs, missing error handling, risky changes)

## Output Format

### When settings are found and relevant

```text
=== Production Issue Settings Analysis ===

Time Window: [start time] to [end time]
[If narrow window: "Note: Using precise ±10 minute window around regression start time"]
[If broad window: "⚠️  Using broad time window - consider narrowing to exact regression start time for better accuracy"]
Issue: [brief description]

Settings Found: [N settings with rollouts in this time window (after filtering auto-rollbacks)]
[If auto-rollbacks found: "Auto-rolled back: [M] settings (see below)"]

--- RANKED FINDINGS ---

1. SETTING_NAME_HERE (High likelihood - rolled out BEFORE regression)
   PR: [#12345](https://github.com/Faire/backend/pull/12345)
   Rollout Time: 2024-03-20 14:23:00 UTC (10:23 AM EDT) - 15 minutes BEFORE regression
   Rollout %: 50% experiment (retailers-treatment → true)

   What it controls:
   - [Brief explanation of what code path this setting enables]

   Why it could be related:
   - Timing: Rolled out shortly before the issue started
   - [Code path analysis showing relevance to symptoms]

   Code locations:
   - src/main/kotlin/com/faire/example/Service.kt:123
   - src/main/kotlin/com/faire/example/Handler.kt:456

2. ANOTHER_SETTING (Possible - verify timestamp, may be DST issue)
   PR: [#67890](https://github.com/Faire/backend/pull/67890)
   Rollout Time: 2024-03-20 14:53:00 UTC (10:53 AM EDT) - 15 minutes AFTER regression
   Note: ⚠️  Timestamp suggests rollout was after regression, but could be timezone conversion error (DST ±1hr)
   [Same structure as above]

--- AUTO-ROLLED BACK SETTINGS (informational) ---

[If any settings were auto-rolled back during the window, list them here:]

SETTING_NAME_ROLLED_BACK
  Rollback Time: 2024-03-20 14:45:00 UTC
  Rolled back by: DataDog Monitor from service X named [monitor name]
  Note: This rollback occurred in response to the incident. If the issue persisted after this rollback, this setting was likely NOT the root cause.

[If none: "No settings were auto-rolled back during this window."]

--- SUMMARY ---

Recommended next steps:
1. Review [PR #12345](https://github.com/Faire/backend/pull/12345) for SETTING_NAME_HERE
2. Check metrics/logs to validate correlation
3. Consider disabling the setting if correlation is confirmed
[If auto-rollbacks present: "4. Note that [SETTING_NAME_ROLLED_BACK] was already rolled back - verify if issue resolved after rollback"]
```

### When no settings are found (VALID AND COMMON)

**NOTE:** This is a perfectly valid outcome. Many production incidents are caused by deployments, infrastructure changes, or external factors - NOT settings.

```text
=== Production Issue Settings Analysis ===

Time Window: [start time] to [end time]
[If window was expanded: "Note: Expanded search to ±1.5 hours (no results in initial ±10 minute window)"]
Issue: [brief description]

Settings Found: 0 settings with rollouts in this time window (after filtering auto-rollbacks)
[If auto-rollbacks found: "Auto-rolled back: [M] settings (see below)"]

--- ANALYSIS ---

✓ No human-initiated setting changes were found during the incident window.

[If auto-rollbacks found:]
--- AUTO-ROLLED BACK SETTINGS (informational) ---

SETTING_NAME_ROLLED_BACK
  Rollback Time: 2024-03-20 14:45:00 UTC
  Rolled back by: DataDog Monitor from service X named [monitor name]
  Note: This was rolled back in response to the incident. If the issue persisted after this rollback, this setting was NOT the cause.

This is a VALID result. The issue is likely caused by:
- Code deployment (check recent commits/deployments)
- Infrastructure change (scaling, pod restarts, network issues)
- External dependency degradation
- Data-driven behavior change

Recommended next steps:
1. Check deployment logs for code changes during the window
2. Review infrastructure metrics and events
3. Check external dependency health
```

### When settings found but none are relevant (VALID)

```text
=== Production Issue Settings Analysis ===

Time Window: [start time] to [end time]
Issue: [brief description]

Settings Found: [N] settings with rollouts in this time window (after filtering auto-rollbacks)

--- ANALYSIS ---

Settings reviewed:
- SETTING_1 ([PR #123](https://github.com/Faire/backend/pull/123)) - Affects [unrelated area X]
- SETTING_2 ([PR #456](https://github.com/Faire/backend/pull/456)) - Affects [unrelated area Y]

None of these settings appear related to the reported issue based on code analysis.

Recommended next steps:
1. Look beyond settings changes
2. Check recent code deployments
3. Review infrastructure and dependency health
```
