# Funnel

Protected branches only (branch gate already passed). The platform Maestro MCP must be
`serverStatus: ready`.

- **Pass 1:** steps 1–7 for **each** failed flow. Diagnose independently. Do not copy another flow's
  RCA. Create no tickets and post nothing yet.
- **Pass 2:** [crash grouping](crash-handling.md#crash-grouping), then step 8 once per triage unit.

Artifact TTL: recording, Maestro log, and device logs last ~7 days. The zip (screenshots, failed-step
hierarchy, logs) lasts ~15 minutes; always pass `include_archive: true` when you will use it.

## 1. List failed flows

`get_cloud_run_status` with `project_id`, `upload_id`, `include_flow_results: true`.

Record each flow with `status: ERROR`: its error string, `failure_reason` / cloud error (e.g.
`App Crashed`, `APP_ERROR`), `run_id`, and app package / bundle id when present.

## 2. Fetch artifacts

`describe_cloud_run` with that flow's `run_id` and `include_archive: true`. Download the zip
**immediately**, before moving to the next flow: pass 1 covers many flows and the zip expires in
~15 minutes.

**Do not transcribe signed artifact URLs into `curl` / a shell string.** GCS signatures are
percent-encoded (`%2B`, `%2F`, `%3D`). Pasting them by hand drops characters and returns HTTP 400
(invalid signature), which is not expiry (expiry is usually 403). Write the MCP JSON to a file, then
download with a parser that never retypes the URL:

```python
import json, urllib.request, zipfile, pathlib
run_id = "<run_id>"
data = json.loads(pathlib.Path(f"/tmp/describe_cloud_run_{run_id}.json").read_text())
url = next(a["url"] for a in data["artifacts"] if a.get("type") == "artifactsArchive")
path = pathlib.Path(f"/tmp/maestro-artifacts-{run_id}.zip")
urllib.request.urlretrieve(url, path)
zipfile.ZipFile(path).extractall(f"/tmp/maestro-artifacts-{run_id}")
```

Use one file and one folder per `run_id` so flows never overwrite each other. If the MCP payload is
already in context, dump it with `json.dump` / `Write` first: the download must read the URL from
that file, not from a recopied string. On 400, refetch `describe_cloud_run` (`include_archive: true`)
and retry with the parser. On expiry (~15 min / often 403), refetch for a fresh link and download
immediately.

From **this run's** `commands.json`:

- failed command (selector, `centerElement`, nested vs unscoped assert)
- resolved setting overrides (`MAESTRO_SETTING_OVERRIDES` / `SETTING_OVERRIDES` /
  `E2E_SETTING_OVERRIDES`)
- E2E test token (`MAESTRO_E2E_TEST_TOKEN` / launch extra `E2E_TEST_TOKEN`)

Disk YAML under the platform test root may have changed after the run. Treat it as expected intent,
not as what executed.

**Pin state (from this run only):**

- **Pinned** = setting key present in overrides JSON with explicit `true`/`false`.
- **Unpinned** = key absent, or overrides empty / `"undefined"`.
- Do not infer pin state from FSL alone; FSL explains what unpinned runs can receive.

Each app's `subflows/launch_app.yaml` merges a few app-wide overrides into every flow (the test's own
value wins). Those merged keys appear in this run's resolved overrides and count as **pinned**.

## 3. Expected vs actual

Expected is the YAML **narrative / goal**. Actual is the failed step on this run (hierarchy ids and
copy, not only a screenshot caption). Crash vs wrong screen vs overlay covering the target.

Do not rewrite Expected to match a later screen because the seeder or a previous step already filled
something the flow was supposed to collect. Example: first-time checkout (address, then VAT, then
payment) must still assert `ADDRESS_ADD_APP_BAR` even if VAT is what appeared.

Decide the **failure surface** (native or mWeb) with [mWeb surface](mweb-surface.md).

## 4. Smoke remap vs test seed (must for smoke uploads)

Smoke uses this app's smoke remap file + smoke data template, not the template next to the YAML
alone.

For this flow's smoke entry, read `env` remaps (retailer/brand/product slots) and compare that slot's
smoke template to the standalone `tests/<dir>/data_template.json` (or platform equivalent).

- **Retailer** smoke: the logged-in actor is a retailer; slots remap `MAESTRO_RETAILER_*`.
- **Brand** smoke: the logged-in actor is a brand; slots `B1`–`B10` remap `MAESTRO_BRAND_1_*` (and
  `MAESTRO_PRODUCT_*`) to `MAESTRO_BRAND_<n>_*`. Retailers `R1`–`R5` are shared and not remapped.
  The slot map is in the `description` of this app's `smoke.json`.

If they do not match the YAML scenario (example: orders YAML, slot with no orders), classify
**Test interaction → smoke remap**. Note the slot, both templates, and what the YAML needs. This
run's `commands.json` shows which email/brand resolved. Do not weaken the assertion to match the
wrong retailer or brand.

## 5. Logs around the failed step

Around the failed-step timestamp, search device logs for native client HTTP and 4xx/5xx.

- **Android:** `device-logcat.txt` — OkHttp `-->` / `<--` only. WebView traffic is not in OkHttp.
- **iOS:** simulator/device log in the archive — native client HTTP equivalent.
- **mWeb surface:** WebView traffic is not in native HTTP logs. Use the Datadog link for that
  traffic. "No native HTTP error" does not mean the backend is fine.
- Launch-time noise (Braze, AppsFlyer, analytics) is not the failed step unless timestamps match.
- `"undefined"` in overrides means **unpinned**, not "ignore assigned settings." Log assignment of a
  setting that names this surface (PDP, home, signup, overlay, filters, orders, inventory, messages)
  **is** evidence for step 6.
- HTTP **200** does not mean the field the UI needs was present. Clients may omit a tag when the BE
  field is missing. HTTP **200** with a field that **must be absent** (example: default shipping
  address on a first-time seed with empty addresses) is still backend / seeder.
- After a tap, search for client navigation / serialization / crash errors. Missing analytics does
  not rule out a client regression if logs show the client error.
- An overlay dismissed at login can return later (PDP / brand / home). If code proves an unpinned XP
  gates that overlay, classify **XP coverage gap**. Otherwise flag it on **this** step as
  **Test interaction → unintended overlay**.

Record **crash evidence** for every flow, not only flows whose cloud error says `App Crashed`: see
[crash evidence](crash-handling.md#crash-evidence).

Datadog (always on the ticket):
`https://app.datadoghq.com/logs?query=%40faire.e2e.e2e_test_token%3A<TOKEN>`, where the token is this
run's E2E test token from `commands.json`.

## 6. Settings (before classify) — mandatory when UI affordance/layout differs

Do this **before** picking a class when expected vs actual differs in **controls present/absent**,
**footer vs chrome placement**, **native vs WebView screen**, or **action labels that name
different affordances** (e.g. footer **Clear all** vs **Clear** elsewhere). Do **not** treat that as
"cosmetic copy drift" or jump to Test interaction.

Also do this whenever logs/hierarchy suggest a gated setting can explain the fail — do not skip
backend FSL because the fail "looks like" a tap/id miss or a layout 200. Skip it for crash flows
unless a setting gates the crashing code path.

**Mobile catalog** (this app's catalog from the App table):

- **Android (Retailer and Brand):** Is the setting in `UserSetting.kt`? Any setting there can be
  overridden via `MAESTRO_SETTING_OVERRIDES` (including `SettingType.Backend`). Overrides cannot pin
  a webview/session XP that is **not** in `UserSetting.kt`.
- **iOS Retailer:** Is the setting in `SettingName` / `SettingDeclarations`? Overrides via
  `SETTING_OVERRIDES` / `E2E_SETTING_OVERRIDES`. Same rule: cannot pin what is not in the catalog.
- **iOS Brand:** Is the setting declared under
  `Apps/Brand/Modules/SettingsKit/Sources/SettingDeclarations/`? Same override keys and same rule. A
  Retailer-only declaration does not make a setting overridable in the Brand app.
- Read overrides from **this run's** `commands.json`, not current disk YAML.
- `"undefined"` / absent key is **not** an override. The run may still have **assigned** buckets in
  device logs.

**Must look up FSL** when device logs assigned a setting that can explain the failed selector /
layout / overlay (example: PDP hierarchy XP on a PDP header miss, overrides unpinned):

1. `search_github_code` `repo: backend` + setting name
2. `search_github_pull_requests` `repo: backend`, `state: merged`, same name
3. `fetch_github_pull_request` for the production-rollout PR

`fetch_github_file_contents` is not required; PR search + PR metadata give `merged_at`. A failed
**required** GitHub MCP call is Slack-and-stop.

- FSL comes from merged PRs (define, staging, production traffic ramp). Use `merged_at`. That is
  backend rollout, not the mobile commit window between two smokes.
- Prerelease inherits production FSL when prerelease is not set explicitly.
- **100% traffic is not 100% treatment** if the treatment ratio is still a split. Unpinned YAML can
  still bucket either way.

If that XP is proven in client code to gate the missing/extra UI, classify **XP coverage gap**. Do
not classify Test interaction or Backend first and then leave FSL as **unconfirmed**.

Write FSL **unconfirmed** only when device logs assigned **no** setting that can explain this fail.
If no setting key is found after a reasonable client search, continue with other classes and note
`unconfirmed: setting key` — do not invent a key. Do not search the frontend repo.

## 7. Classify

Pick one primary class from evidence for **this** failure **after** step 6. Put that Linear priority
on the ticket. The class is independent of the failure surface: an mWeb failure still gets one of
these classes.

| Class                                                  | Priority | Linear `priority` | When                                                                                                                                                                                                                      |
| ------------------------------------------------------ | -------- | ----------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Client regression** (crash, serialization / parsing) | Urgent   | 1                 | A **client code** change made the app crash, or fail to decode / map a response the contract allows (client decode or mapping error in logs). Keep the assertion.                                                         |
| **Client regression** (navigation, stale test, other)  | High     | 2                 | A **client code / product path** change broke the expected E2E path: navigation / routing failure after a tap, or **stale test** — product added a screen/step the YAML never handles. Keep the assertion or update YAML. |
| **Test interaction**                                   | High     | 2                 | Expected control was on-screen; Maestro missed focus / scrolled too early / typed into the wrong control / stale selector after design-system migration. **Only after** settings funnel when affordance/layout differed.  |
| **Test interaction → unintended overlay**              | High     | 2                 | A modal covered the target. Flag id + copy. Engineer decides assert vs bypass.                                                                                                                                            |
| **Test interaction → smoke remap**                     | Urgent   | 1                 | Smoke slot seed does not match the YAML.                                                                                                                                                                                  |
| **XP coverage gap**                                    | High     | 2                 | YAML assumes one experiment branch; setting was not pinned (or cannot be). Product did what the XP says. Overlay/extra screen **because of that XP** + setting proven in code → XP, not Test interaction.                 |
| **Backend issue**                                      | Medium   | 3                 | 4xx/5xx on the call that feeds the failed UI, **or** HTTP 200 missing a required field, **or** HTTP 200 with a field the seed/contract says must be absent. Do not weaken the assertion.                                  |

**Client regression type.** The type sets the priority; name it in the RCA as one of `crash`,
`serialization / parsing`, `navigation`, or `stale test`. Use `crash` whenever the flow has app-crash
evidence. Use `serialization / parsing` only when this run's logs show a client decode or mapping
error; if the payload itself breaks the contract (missing required field, field that must be absent,
4xx/5xx), the class is **Backend issue** instead. Without that log evidence, the type is not
`serialization / parsing`.

**Heuristics:**

1. **Stale test / new product step:** waiting on or stuck before a screen product added (YAML never
   handles) → **Client regression** (High), RCA: stale test — product path changed; update YAML. Do not
   call Test interaction without proving a mistap.
2. Missing option ≠ missing sheet — no sheet chrome → presentation/overlay/interaction, not "option
   removed," unless logs prove nav/crash after open.
3. Sticky footer `scrollUntilVisible` overshoot → usually Test interaction (after the settings funnel
   if the affordance set also changed).
4. A11y id gone after design-system migration, control still visible → Test interaction (stale
   selector), unless intentional removal.
5. "Also failed on prior smoke" is not a class — still run the funnel.
6. Same flow, different signature ≠ Linear duplicate.
7. A flow with app-crash evidence is always **Client regression (Urgent)**, even when a bad backend
   payload triggered it (the client must not crash; note the payload in the RCA).

A client regression can hit several flows in one upload with the same exception. If it is an app
crash, [crash grouping](crash-handling.md#crash-grouping) puts those flows on one ticket. Non-crash
failures stay one ticket per flow; restate the error on each. "Same as the other flow" is not an
RCA. A Slack reply that already named a PR is not the RCA until **this** run's logs show it.

**Overlays already dismissed at login:** login / signup subflows may already dismiss known conductor
/ cart nudge buttons. Those bypasses are valid. Non-critical modals can follow the same pattern;
triage flags them when they block this step.

## 8. Previous smoke / culprit commits

Run once per triage unit, after crash grouping.

Find the immediately previous **same-platform, same-app** smoke upload (`retailer-smoke-*` for
Retailer, `brand-smoke-*` for Brand) with Slack MCP `slack_read_channel` on
`#mobile-e2e-notification` (`latest` = this parent `ts`). Match on **Repo** and on the upload URL's
`project_id`; a Retailer upload is never the previous run for a Brand upload, or the reverse. Record
that flow's result. Do not use Slack search. If you cannot find it, write **unconfirmed**.

Previous **PASS**, this **FAIL** means **something changed**. It is not flaky by itself. Steps 4–6
already cover setting on, BE down / bad payload, overlay, smoke remap, client crash. Those steps use
**this run** plus, for a gated setting, **backend** FSL/`merged_at`; they do not walk mobile commits.
Disk YAML / settings catalog is current `main` as intent; what executed is this run's
`commands.json`.

**Mobile commit story** (owning repo between that previous run and this run) only when the primary
class is **Client regression** and this fail is the same product error (same selector miss plus the
same client exception / same missing screen). Name suspect commits/PRs on that protected branch in
that window that touch the failing surface. Put them on the ticket. Do not hunt backend commits
except FSL.

For a crash group: record the previous-smoke result for **each** affected flow, and produce one
suspect commit/PR list for the crash signature (prefer commits touching the file / type of the top
in-app frame and its callers).
