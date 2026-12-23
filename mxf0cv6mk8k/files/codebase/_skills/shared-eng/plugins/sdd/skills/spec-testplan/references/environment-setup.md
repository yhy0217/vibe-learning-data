## Required MCP Tools

- github-remote:search_github_code
- github-remote:search_github_pull_requests
- github-remote:fetch_github_diff
- github-remote:fetch_github_file_contents
- github-remote:fetch_github_issue
- github-remote:fetch_github_pull_request
- `mcp__notion__notion-create-pages`
- `mcp__notion__notion-fetch`
- `mcp__notion__notion-update-page`
- `mcp__plugin_slack_slack__slack_read_thread`
- `mcp__plugin_slack_slack__slack_read_channel`
- `mcp__plugin_slack_slack__slack_search_public_and_private`

## Output Format (Required)

### Section 3: Environment Setup

**Purpose:** how to **run** the spec—**environment**, **client**, **browsers**, and
**where/how** non-account settings are changed. Do **not** repeat brand/retailer
**Required Configuration** rows here; that stays in **Accounts and Data Setup**. This
section answers “what stack and which global toggles for this test pass.” Get the information for the sections here from the docs only; don't guess anything. If the docs don't mention it, mark it as N/A.

1. **Environment** — `staging (staging.faire.dev)` vs `prod (faire.com)`; default **staging** for testing unless the source docs explicitly require prod. Note: data/fixture limitations (e.g. **staging-only** brands).
2. **Platform** — one or more of: **web**, **mobile web**, **native iOS / Android
   app**; call out when a **subset** of scenarios is platform-specific.
3. **Browsers (web / mobile web)** — which **browsers** and context (e.g. latest
   **Chrome** + **Safari**; **Android Chrome** for mWeb). Omit or “N/A” for **app-only**
   runs.
4. **Settings — what and how to change** — for each **non-data** control the execution
   needs (flags, team settings, session toggles, admin pages): the **intended value**;
   and **where** the tester changes it: **Faire admin**, **Faire Dev Tools** (browser
   extension) / session, **in-product** UI, etc. Vague “turn on the flag” is not enough.
5. **Setting dependencies** — when **order matters**, one setting **requires**
   another, or a combination is invalid; note **conflicts** with parallel-safe
   rules in `references/scenario-generation.md` (**Hard Rules §5**) when shared state is unavoidable.
6. **Settings and time** — time-bound or schedule-dependent behavior: **experiments** with
   dates, business-date vs **wall-clock**, payout/statement windows, **midnight/UTC** edge
   cases, or anything a tester must align with a **clock** or calendar.

**Legacy heading:** `## Test setup` may appear on some pages—merge into the structure
above under the top-level `## Environment Setup` section of the spec.
