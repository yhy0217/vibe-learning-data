# Investigate setting exposure, code paths, and assignment

Use this reference when diagnosing which FSL value took effect, who a setting
actually reaches, what code path it controls, or why experiment assignments
diverge from clicks or impressions. This file is the **canonical source** for
shared Faire settings environment precedence, exposure sizing, generic code
tracing, and experiment assignment triage. Automated E2E culprit-finder and
Warp Fab jobs keep their fixed entry-point skill names and E2E-specific
contracts (`settings-environment-map`, `setting-code-mapping`,
`experiment-assignment-triage`), deferring here when the `default-eng` plugin
or `shared-eng` checkout is available.

## 1. Resolve environment and exposure

Pin down the exact setting name, runtime environment, audience/client, and time
window before concluding a setting caused a defect.

- **Test/non-prod runtime mapping** (never infer from `Samurai mode: production`,
  which is only an execution-mode label):
  - **Sandbox / main E2E:** reads explicit **STAGING** FSL values (including
    `productionAndStaging`), else the setting `defaultValue`. A production-only
    percentage ramp does not affect these runs.
  - **`staging2`:** check an explicit **STAGING2** block (`staging2 { ... }`)
    first; only when absent, fall back to **STAGING**, else `defaultValue`.
  - **Prerelease / smoke tests:** check an explicit **PRERELEASE** block first;
    only when absent, fall back to **PRODUCTION**, else `defaultValue`.
  - **`tools2`:** check an explicit **TOOLS2** block (`tools2 { ... }`) first;
    only when absent, fall back to **PRODUCTION**, else `defaultValue`.
- **Who a production setting actually reaches** (an override-only setting is not
  a customer-facing cause):
  1. **FSL file at the relevant commit:** read `*SettingsConfigurationModule.kt`
     under `src/settingsValues` in `Faire/backend` or `*.fsl.ts` in
     `Faire/frontend`. Check explicit environment blocks for the target
     environment first (`STAGING`, `STAGING2`, `PRERELEASE`, `TOOLS2`,
     `PRODUCTION`; note `productionAndStaging` seeds both `PRODUCTION` and
     `STAGING`), and apply framework fallback only when that block is absent
     (`STAGING2` → `STAGING` → `defaultValue`; `PRERELEASE` / `TOOLS2` →
     `PRODUCTION` → `defaultValue`; `STAGING` / `PRODUCTION` → `defaultValue`;
     `TEST` → `defaultTestValue`).
  2. **Test segments match no one:** `testSegment(...)` / `active: false`
     segments only serve identifiers with an explicit bucket override.
  3. **Production overrides (Snowflake):** query
     `analytics.production.setting_overrides` by `setting_name` (and by the
     reporter's identifier token matching the setting's `identifierType`; if
     unclear, check every token the reporter has):

     ```sql
     SELECT override_bucket_name, COUNT(*) AS overrides
     FROM analytics.production.setting_overrides
     WHERE setting_name = '<NAME>'
     GROUP BY 1;

     SELECT override_bucket_name
     FROM analytics.production.setting_overrides
     WHERE setting_name = '<NAME>' AND identifier = '<TOKEN>';
     ```

     Check per-env `isManualOverride` separately via Settings MCP
     (`fetch_setting_configuration`, covering staging and production) or the
     settings API when available — `setting_overrides` covers bucket overrides
     only.

  4. **Assignments are history, not current exposure:**
     `analytics.kinesis.setting_assignments` retains rows after ramp-down or
     audience changes, omits identifiers on the default path, and can miss
     dropped/queued events. Size current exposure from steps 1–3, not row
     counts in `setting_assignments` (and filter `AND NOT is_pretest` when
     counting historical assignments).
  - **Sizing rule:** size impact by whoever reads the defective value under
    step 1's production block (percentage, active segment, or default). Size by
    step 3's override counts only when the value is reachable solely through
    test segments.
  - **Limitation:** Snowflake shows production overrides and assignments only.
    Record staging/prerelease overrides and missing history as not established.

## 2. Trace setting to code behavior (Steps 1–5)

1. **Find definitions and runtime config** for the environment that actually
   served the traffic (using section 1).
2. **Find all consumers** across reachable repos (backend, web, mobile). Do not
   stop at the first hit; consult [platform skills](platform-skills.md) for
   repo-local declaration and reader patterns and
   [settings-mobile](settings-mobile.md) when mobile refresh/cache delays or
   client defaults may explain the symptom.
3. **Trace beyond wrappers** (settings clients, generated config, SDK wrappers)
   to the concrete branch, template, or response shape controlled.
4. **Compare old vs new behavior** and state whether the difference explains the
   symptom. Mark unreachable cross-repo evidence `unchecked`; reserve
   `contradicted` for code that disproves the mechanism.
5. **Confirm the setting is still read on current `main` (`still_read_on_main`)**
   before recommending a setting flip or revert as the cause/fix — if a later
   commit already deleted the flag or its reader, reverting an earlier flip
   changes nothing.

## 3. Triage experiment assignment vs click/impression mismatches

Before diagnosing a logging bug:

1. **Check production setting history first** — use the Settings MCP
   `get_setting_history` tool when available (covers staging and production),
   else fall back to
   `faire api call "/api/setting/history" --env production --method POST --raw --data '{"setting":"<NAME>","max_revisions":25}'`:
   verify whether the experiment was at 100% for the entire window, whether
   audience/stages changed, or whether a manual override superseded code config.
2. **Identify true assignment surfaces in code** vs read-only/logging-only
   surfaces, and check whether control and treatment render identical surfaces
   or extra companion banners.
3. **Build apples-to-apples analytics queries** matching date window,
   audience/client scope, actual assigning surfaces, and distinct identifier
   type (`user`, `retailer`, `session` — do not compare retailer-token
   assignments in `analytics.kinesis.setting_assignments` to `USER_ID` clicks in
   `analytics.kinesis.events` without joining via `analytics.canonical.retailers`;
   always filter `AND NOT is_pretest`).
4. **Split shared taxonomies and rollout periods** by component/container type,
   before vs after full rollout, surface, and device/webview class before
   diagnosing residual gaps.
5. **Classify residual gaps carefully:** separate "assignment never called"
   from "async assignment queued then lost during navigation, `_blank`, or
   mobile/webview backgrounding" (React unmount alone rarely stops the current
   click handler).

Summarize in order: (1) whether the assignment pipeline is healthy, (2) what
rollout/scope explains, (3) any residual gap after full rollout and owning
surface/client class, and (4) the best hypothesis plus any missing data or
unknowns.
