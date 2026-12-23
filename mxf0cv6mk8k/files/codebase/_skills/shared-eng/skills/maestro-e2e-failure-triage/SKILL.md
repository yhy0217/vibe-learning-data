---
name: maestro-e2e-failure-triage
description: >
  Unattended triage of a failed Maestro Cloud E2E upload for Faire's Retailer and Brand iOS and
  Android apps, posted in #mobile-e2e-notification. Gates on branch, diagnoses each failed flow,
  files one Linear ticket per root cause (app crashes grouped across flows), alerts the platform
  on-call for crashes on main, marks mWeb failures as Frontend-owned, and replies in the Slack
  thread. Use when a Maestro failure notification needs triage or an automation passes a
  #mobile-e2e-notification message link.
metadata:
  product_area: E2E
  id: f7bc52e6-1a80-483b-bebb-31859a98b866
  version: 1
---

# Maestro E2E failure triage

Input: a link to the parent Maestro Cloud post in Slack `#mobile-e2e-notification` (`C0ATSU16KAM`).

Run this skill end to end. Do not wait for a human. Do not invent. If a fact is not in this run's
artifacts, write **unconfirmed**.

## Hard rules

- **Do not** run tests on a local simulator/emulator. **Do not** cloud re-run flows.
- **Do not** invoke any Maestro tool except `get_cloud_run_status` and `describe_cloud_run`. Do not
  call `run`, `list_devices`, `inspect_screen`, `take_screenshot`, `run_on_cloud`, or
  `./e2e … --cloud`.
- This runs **unattended**. Never ask a human for confirmation, clarification, or filesystem
  permission. Create temp dirs / download folders as needed without asking.
- When something is unclear or incomplete: keep investigating with the available tools, pick the
  best-supported class, and write `unconfirmed: <what is missing>` on the ticket (and in Slack only
  when stopping). Do **not** pause for a human mid-funnel.
- **Slack-and-stop:** if **any** MCP tool fails (`error`, `needsAuth` that does not recover,
  `serverStatus` not `ready`, or the call returns an error), reply in the Slack thread with the tool
  and the error, then **stop immediately**. No Linear. No more funnel. Do not continue with
  **unconfirmed** as a substitute. If Slack itself failed, stop; do not keep calling other MCPs.

## Scope

Parse `Repo:` from the parent Maestro post to pick the **platform**, then the upload URL's
`project_id` to pick the **app**.

### Platform

|                       | **Android**                                                | **iOS**                                                               |
| --------------------- | ---------------------------------------------------------- | --------------------------------------------------------------------- |
| Repo                  | `faire/android`                                            | `faire/ios`                                                           |
| Feature branch        | anything not protected for this app (see App) except `N/A` | same                                                                  |
| Maestro MCP           | `project-0-android-maestro`                                | `project-0-ios-maestro` (or the iOS Maestro MCP id in this workspace) |
| Test YAML root        | `E2ETests/<app>/tests/`                                    | `e2e/<app>/tests/`                                                    |
| Smoke remap           | `E2ETests/<app>/smoke/smoke.json` (+ smoke data template)  | `e2e/<app>/smoke/smoke.json` (+ smoke data template)                  |
| Override env keys     | `MAESTRO_SETTING_OVERRIDES` → `E2E_SETTING_OVERRIDES`      | `SETTING_OVERRIDES` → `E2E_SETTING_OVERRIDES`                         |
| Device logs           | `logs/device-logcat.txt` (OkHttp)                          | simulator / device log in archive (native HTTP)                       |
| Crash alert channel   | `C026WNYBX8U`                                              | `CMS4H3QNP`                                                           |
| On-call mention       | `<!subteam^S0BBUADGKRN>`                                   | `<!subteam^S0BAWKTM5J9>`                                              |
| Linear team           | **Mobile E2E**                                             | **Mobile E2E**                                                        |
| Always Linear label   | `bug`                                                      | `bug`                                                                 |
| Platform Linear label | `Android E2E`                                              | `iOS E2E`                                                             |
| GitHub PR search      | `repo: android` / `Faire/android`                          | `repo: ios` / `Faire/ios`                                             |

If `Repo:` is neither `faire/android` nor `faire/ios`: **stop**. Do nothing.

### App

`<app>` is `retailer` or `brand`. Decide it from the upload URL's `project_id`. The upload name
prefix (`retailer-…` / `brand-…`) must agree; if it does not, trust `project_id` and note the
mismatch on the ticket.

|                            | **Retailer** (`<app>` = `retailer`)              | **Brand** (`<app>` = `brand`)                                                         |
| -------------------------- | ------------------------------------------------ | ------------------------------------------------------------------------------------- |
| Android Maestro project_id | `proj_01k96g1r6xf3e9zn9cqgvy7f3f`                | `proj_01m6s6kk3zevva3r1n9638nbxb`                                                     |
| iOS Maestro project_id     | `proj_01k83t4cszev5vpfvnnhe3m9pm`                | `proj_01k83tcnkzf319c17325pd58ez`                                                     |
| Android protected branches | `main`, `release_X.Y.Z` (e.g. `release_26.32.0`) | `main`, `brandVersionX.Y.Z` (e.g. `brandVersion26.47.0`)                              |
| iOS protected branches     | `main`, `versionX.Y.Z` (e.g. `version26.33.0`)   | `main`, `brandVersionX.Y.Z` (e.g. `brandVersion26.43.0`)                              |
| Android settings catalog   | `UserSetting.kt`                                 | `UserSetting.kt` (shared)                                                             |
| iOS settings catalog       | `SettingName` / `SettingDeclarations` (Retailer) | `Apps/Brand/Modules/SettingsKit/Sources/SettingDeclarations/` (`SettingName+*.swift`) |
| Smoke upload name          | `retailer-smoke-*`                               | `brand-smoke-*`                                                                       |
| Linear title prefix        | `[E2E][<Android\|iOS>]`                          | `[E2E][<Android\|iOS>][Brand]`                                                        |

If `project_id` is not one of the four above for this platform: **stop**. Do nothing.

`X.Y.Z` means exactly three dot-separated numbers. Any other `brandVersion…` branch (e.g.
`brandVersionPrototype`, `brandVersion/order-writer-e2e-fixes`, `brandVersion244800`) is a
**feature branch**.

**Do not** treat iOS `versionX.Y.Z` as a feature branch for Retailer. **Do not** require Android's
`release_` shape on iOS. **Do not** treat `release_X.Y.Z` / `versionX.Y.Z` as protected for Brand,
or `brandVersionX.Y.Z` as protected for Retailer.

## Trigger

Run only when the parent Slack post is a Maestro Cloud upload with **at least one failed test**.

- Skip (no ticket, no reply) when the post is all-pass / success.
- If **Branch** is `N/A`: **stop**. Do nothing. Local-session cloud runs; the developer handles them.
- Do not treat a named PR in the parent message as the RCA. Re-run the funnel for any flow you
  triage on a protected branch.
- A failed upload / `retailer-smoke-*` / `brand-smoke-*` name does **not** skip the branch gate.
  Routing is by **Branch**, **Repo**, and **App**, not by upload name or failure count.

## Parse Slack

Use the **parent Maestro post only** (Slack MCP `slack_read_channel`, `latest`/`oldest` around the
parent `ts`). Do not read thread replies for facts.

From `https://faire-wholesale.slack.com/archives/<channel>/p<digits>`, `message_ts` / `thread_ts` is
the digits with a `.` before the last 6 characters (`p1787004158623739` → `1787004158.623739`).

Parse **at least**:

- **Repo** (must bind to a Platform row or stop)
- **Branch**
- **Upload name** (smoke vs pr-only vs single-test; `retailer` / `brand`)
- Maestro **upload URL** → `project_id` (`proj_…`), `upload_id` (`mupload_…`), `app_id` if present
- **App** from `project_id` (must bind to an App row or stop)

Failed flow names and `run_id`s come from `get_cloud_run_status`, not from Slack.

- Upload: `https://app.maestro.dev/project/<project_id>/maestro-test/app/<app_id>/upload/<upload_id>`
- Flow: `https://app.maestro.dev/project/<project_id>/maestro-test/flow/<run_id>`

Flow name → YAML: strip any numeric prefix (`09_categories_test` → `categories_test`), then find
`<name>.yaml` under that platform's test root for **this app** (e.g.
`e2e/brand/tests/orders/orders_search_test.yaml`). Do not assume the directory equals the flow name;
Brand groups several flows per directory. Never look under the other app's test root.

## Branch gate (mandatory — before Maestro, Linear, or the funnel)

Apply this gate **immediately** after parsing **Repo**, **App**, and **Branch**. Do **not** call
`get_cloud_run_status`, `describe_cloud_run`, Linear (`list_issues` / `save_issue` / `get_issue`),
or enter the funnel until this gate says the branch is **protected**.

1. **Branch** is `N/A` → **stop** (already covered in Trigger).
2. **Branch** is **not** protected for this platform **and app** and not `N/A` → go to **Feature
   branch (notify only)** and **stop** after that section.
3. **Branch** is protected → continue to **Protected branches**.
   - Retailer: `main`, `release_X.Y.Z` (Android), `versionX.Y.Z` (iOS).
   - Brand: `main`, `brandVersionX.Y.Z` (both platforms).

Upload name (`retailer-smoke-*`, `brand-smoke-*`, etc.) and "tests failed" status must not reorder
this gate.

## Feature branch (notify only)

1. Resolve branch → PR → author (GitHub MCP `search_github_pull_requests` on the owning mobile repo).
2. Map GitHub author → Slack user with `slack_search_users`. Try **in order until one hits** — do not
   stop after the first miss:
   1. GitHub login / username
   2. GitHub profile name (display name)
   3. Public/org email from the PR author (if available)
   4. `<github-login>@faire.com`, only if 1–3 failed and the login looks like a real handle

   Stop once you have a confident match. Do not invent a Slack user.

3. Reply **in thread**, always (even if the Slack user is unconfirmed). Hyperlink `#<number>` to the
   GitHub PR:
   - Matched: `@user E2E results for PR: #<number>`
   - Unmatched: `E2E results for PR: #<number> (Slack user unconfirmed for GitHub @<login> / <name>)`
4. **Stop.** No Linear. No funnel. No Maestro cloud status/artifacts. No cloud re-runs. No crash
   alert.

## Protected branches

Run in this order:

1. **Pass 1 — each failed flow:** [funnel](references/funnel.md) steps 1–7. Diagnose each flow
   independently; do not copy another flow's RCA. Decide the failure surface with
   [mWeb surface](references/mweb-surface.md) and record crash evidence with
   [crash handling](references/crash-handling.md). Create no tickets and post nothing yet.
2. **Pass 2 — group:** [crash grouping](references/crash-handling.md#crash-grouping) turns the
   failed flows into **triage units**:
   - **Crash group:** all failed flows in this upload that share one crash signature. One unit,
     however many flows.
   - **Single flow:** each failed flow that did not crash.
3. **Funnel step 8** once per triage unit.
4. **Per triage unit:** [duplicate check, then Linear ticket](references/linear-ticket.md) — one
   ticket on team **Mobile E2E**, unless the duplicate check reuses an open issue.
5. **Per triage unit:** one Slack thread reply on the original Maestro post (`thread_ts` = parent).
   Always post, including when the ticket was reused.
6. **Crash alert:** only when **Branch** is exactly `main` and at least one crash group exists — one
   post per upload, after every ticket is created or reused. See
   [crash alert](references/crash-handling.md#crash-alert-main-only).

Do not patch YAML or app code. Do not paste the RCA in Slack. No Slack emoji reactions required.

### Slack thread reply (verbatim shape)

Single flow:

```text
Triage for <flow_name>

Class: <class> (<priority>)
Ticket: <linear url>
```

Crash group:

```text
Triage for app crash: <crash signature>

Class: Client regression (Urgent)
Affected flows (<n>): <flow_1>, <flow_2>, …
Ticket: <linear url>
```

Add these lines when they apply:

- Failure surface is mWeb: `Owner: Frontend (mWeb page)`
- Product Area unmatched/missing: `Note: Product Area unmatched (<tag or missing>)`

## Boundaries

- Stay in the owning mobile repo (`faire/android` or `faire/ios`) and the tools in
  [tools](references/tools.md). Frontend is out of bounds: never search or read the frontend repo.
  For mWeb failures, name Frontend as owner on the ticket; do not investigate frontend code.
- Stay in **this app's** test root, smoke files, settings catalog, and WebView screen list. Retailer
  and Brand share repos but not tests, seeds, or (on iOS) settings declarations.
- Backend is never the mobile workspace. Setting definition, FSL, and when production was enabled:
  GitHub MCP on `Faire/backend` only (required on the XP path when a setting can explain the fail).
- Always include the Datadog link on any ticket you create (crash group: one per affected flow).
- Do not invent live assignment lookups or extra investigation beyond this skill.
- Point at the issue and suggest a light fix. Do not prescribe a full YAML rewrite; downstream owns
  the outcome.

## Out of scope

- Non-`faire/android` / non-`faire/ios` repos; Maestro projects other than the four in the App table
- Healing YAML or app code
- Local device / cloud re-runs / flake matrices / "Strong flaky" as a class
- Asking humans for confirmation or filesystem permission
- Reading thread replies as facts
- Backend commit hunting except FSL
- Frontend repo search, including for mWeb failures (name Frontend as owner only)
- Overriding Product Area away from the YAML tag; inventing Product Area or setting keys
- Creating a Linear ticket without the `bug` label
- Triaging `Branch: N/A` or success posts
- Full triage / Linear / Maestro artifacts on feature branches (notify-only only)
- Mixing Retailer and Brand tests, smoke slots, settings catalogs, WebView screens, previous-smoke
  runs, or duplicate tickets
- Grouping non-crash failures into one ticket; treating system kills as app crashes
- Crash alerts on any branch other than `main`

## References

- [funnel.md](references/funnel.md) — steps 1–8: artifacts, expected vs actual, smoke remap, logs,
  settings, classes, previous smoke
- [crash-handling.md](references/crash-handling.md) — crash evidence, system kills, crash
  signature, grouping, crash alert
- [mweb-surface.md](references/mweb-surface.md) — WebView screens per app, native vs mWeb, Frontend
  ownership
- [linear-ticket.md](references/linear-ticket.md) — duplicate check, labels, title, sections,
  suggested fix
- [tools.md](references/tools.md) — which MCP tool for each need
