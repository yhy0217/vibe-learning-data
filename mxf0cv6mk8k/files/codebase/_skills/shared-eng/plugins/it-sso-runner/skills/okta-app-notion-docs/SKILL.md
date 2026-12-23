---
name: okta-app-notion-docs
description: This skill should be used when the user wants to "create Notion documentation for an app", "add an app to the Apps & Services Catalog", "document an Okta integration in Notion", "draft the catalog page for an app", or otherwise produce the per-app Notion page that accompanies an Okta/Opal integration at Faire. Runs twice per integration — a draft pass right after the Jira intake is read (this is the access gate — SSO Status and Provisioning Status = In Progress) and a finalize pass after the Okta and Opal PRs have applied. Invoked by the `okta-app-integration` moderator at stages 1 and 4; pairs with `okta-app-terraform-pr` and `okta-app-opal-pr`, which cut the PRs whose merged config the finalize pass reads.
metadata:
  id: a49ca279-a3fe-4d4e-812a-584f39784d53
  product_area: IT_IAM
  version: 4
---

# Okta App → Notion Catalog Documentation

Every Okta/Opal integration gets a page in the **Apps & Services Catalog** in Notion. This skill runs **twice** per integration:

| Pass         | When                                                                                                                  | What                                                                                                                                                                           |
| ------------ | --------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| **Draft**    | Right after the Jira intake form is read — _before_ any Terraform                                                     | **Create** the page from the intake form + SSO doc. `SSO Status` and `Provisioning Status` = **`In Progress`**.                                                                |
| **Finalize** | After the Okta PR and every Opal part are merged **and applied** (a UI-first cleanup PR still open doesn't hold this) | **Update** that same page: `SSO Status` → `Complete`, `Provisioning Status` → `JIT Complete` / `SCIM Complete`, `Managed via Opal?`, final groups and Okta config in the body. |

**The draft pass is the access gate for the whole workflow.** Only people with edit access to the catalog may run these integrations, and Notion enforces it directly: the first **write** — the page create, or the update of an existing page the search found — runs as the technician, so a permission failure on that write means _stop_ — they lack the required access and must not continue to the Okta/Opal stages. A successful search is not the check (read access is enough to find a page); the write is. Don't look for a softer pre-check; the Notion API has no "can I edit?" call.

## Draft pass

- **Before creating anything, query the catalog for an existing page whose `Software` matches the app name** — always, not only when the moderator flagged a re-run, because the ticket's `sso-runner` label can be missing. If one exists, update it instead of creating a second page: fill only the properties that are empty and leave filled ones alone (they may be finalized or hand-corrected), and set each status to `In Progress` **unless** it already reads `Complete`, `JIT Complete` or `SCIM Complete` — a completed status is written back unchanged, never downgraded; any other value (empty, `Available`, `Need to purchase`, `Unsure`, `Unavailable`) does move to In Progress, because those describe the app before anyone integrated it and this run supersedes them. **Always issue that update call, even when nothing changes** — Notion checks edit permission on the call, not on the diff, and this write is the access gate; a no-op must still be a real write. Otherwise create the page (see _Where the page goes_). Fill every property the intake form and SSO documentation already answer — name, purpose, the three people fields, vendor contact, `SOX In-scope` (from the sensitive-data answer), `Login Method` (from the SSO doc's protocol), `Provisioning Method`, `Active Status`.
- On a page you **created**, set **`SSO Status` = `In Progress`** and **`Provisioning Status` = `In Progress`**. On an existing page, the same — except a status already at `Complete`, `JIT Complete` or `SCIM Complete` stays as it is (the rule above).
- Leave `Managed via Opal?` unset — it isn't knowable until the Opal PRs land.
- **`Active Status` describes the tool itself, not the integration.** By the time an intake request reaches IAM the tool is normally already in use, so default to **`Active`**. The exception comes from the intake form's ZIP question: if the request is **not** approved in ZIP (answer is `No`, blank, or there's no link), set **`Proof of Concept`** and flag it — the tool isn't procured yet. Either way the row is visible in the catalog's default views, which is what you want for an in-flight integration.
- Body: write the template sections with what is known. Where the requestable groups or Okta config aren't settled yet, say so plainly ("to be confirmed at finalize") rather than guessing, and open the body with one line noting the integration is in progress.
- **Record the page URL** — the finalize pass updates this page. Never create a second one.
- **UI-first path:** when the technician pastes the Okta app JSON (from the Rockstar extension's API Explorer, `GET /api/v1/apps/${appId}`), update the draft **immediately** — don't hold it for finalize. `signOnMode` `SAML_2_0` → `Login Method` = Okta SSO (SAML); `OPENID_CONNECT` → Okta SSO (OIDC). `features` containing `SCIM_PROVISIONING` / `PUSH_NEW_USERS` / `GROUP_PUSH` → `Provisioning Method` = SCIM; otherwise the intake form's answer (usually JIT). `label` confirms `Software`.

## Finalize pass

- Re-fetch the page (by the URL/ID recorded at draft) and read the merged Okta + Opal config.
- Update properties: `SSO Status` → `Complete`, `Provisioning Status` → `JIT Complete` or `SCIM Complete` (matching `Provisioning Method` — there is no plain `Complete`), `Managed via Opal?` per the rule below. If `Active Status` was set to `Proof of Concept` at draft, check whether ZIP approval has since landed and flip to `Active` if so; otherwise leave it.
- Replace the body with the final content — the actual requestable groups, the real provisioning path, escalation paths, and the Okta config section from the merged Terraform. Remove the "in progress" line.

## Where the page goes

- **Database:** 📖 Apps & Services Catalog — `434942894c5d4bd192ac7f5eb374cd7b`
- **Data source (parent for new pages):** `collection://09a61958-df99-481e-8b46-33c69ba6e0eb`
- **Default page template:** `3a42efb5c25a80fa8b2ac0e2bbdb90dc` ("Apps and Services sub-page template")

Create with `notion-create-pages`, parent `{"type": "data_source_id", "data_source_id": "09a61958-df99-481e-8b46-33c69ba6e0eb"}`. **Do not** apply the template via `template_id` — write the body yourself so the bracketed placeholder notes are already resolved (see below). Re-fetch the database first if it's been a while; the schema/property names can change.

## Gathering the facts first

Pull real values before writing — do not guess:

- **The ITIAM intake ticket** (see `okta-app-integration` Stage 0): app purpose → `Description`; business owner → `Service Owner`; technical POC → `Tool Admin`; the task's `assignee` → `IAM Engineer`; vendor contact(s) → `Vendor Contact`; sensitive-data type → `SOX In-scope` (financial / payment data → `Yes`; anything else → `No`; blank → `Unsure`); SCIM / provisioning method → `Provisioning Method`; the internal escalation channel → page body.
- **Okta stack** (`apps/<app>/` in the `Faire/it-eng-iam-okta-terraform` clone — default `~/it-eng-iam-okta/it-eng-iam-okta-terraform`; use the tech's actual path): app type (SAML/OIDC), app ID, redirect/SSO URIs, auth policy, groups claim, the `App-<App>-*` and role groups, provisioning signals (SCIM vs group-claim/JIT vs manual).
- **Opal stacks** (in the `Faire/platform-configs` clone — default `~/platform-configs`): `infra/terraform/sox/it_engineering/opal-okta-groups/` (`group_configurations.tf`, `group_nesting.tf`, `catalog_mappings.tf`) for which groups are requestable, their durations, visibility and nesting; `infra/terraform/sox/it_engineering/opal-config/` for the approver owner (`owners.tf`), the app tile (`resource_configurations.tf`) and any access rules (`access_rules.tf`).

## Page icon / logo

Before defaulting to a generic emoji icon, look for the app's real logo:

- The Okta app stack references one via the module's `logo` (e.g. `apps/<app>/resources/assets/<app>.png`).
- A local logo folder, if the technician keeps one (e.g. `~/Documents/App Logos/revealhold.png`).

**Constraint:** the Notion MCP `icon` parameter accepts only an emoji or an _external image URL_ — it cannot push a local file, and there is no Notion file-upload MCP tool. A local logo can become the icon only through the **Notion UI**: icon picker → **Upload** tab → _Upload an image_ (or ⌘+V to paste).

Do not expect to do the upload yourself via browser automation: **Notion (`app.notion.com` and `www.notion.so`) is blocked by org policy in the managed Chrome**, so the browser route dead-ends. Nor can you self-host: a public host isn't available, and the logo committed in the private Okta repo isn't publicly fetchable (private-repo raw URLs 404 for Notion's server-side fetch).

So, in practice, to set a real logo when only a local PNG exists (e.g. `~/Documents/App Logos/<app>.png`):

- If a **public** URL exists (e.g. the app's Okta CDN logo URL, `*.oktacdn.com`), set it via MCP.
- Otherwise hand the user the exact file path and point them to the Upload tab — they do it in the UI.

If no logo is available anywhere, **ask the technician for one** (a file they can upload, or a hosted URL) — don't fall back to a generic emoji. Leave the icon unset until they provide it, and list it among the items still open.

## Properties

**Fill only these fields** — they are the ones populated on the reference page (RevealHold, linked at the end); everything else in the schema is archaic and stays blank: `Software`, `Description`, `Active Status`, `Login Method`, `Provisioning Method`, `Provisioning Status`, `SSO Status`, `Managed via Opal?`, `IAM Engineer`, `Service Owner`, `Tool Admin`, `Vendor Contact`, `SOX In-scope`, `Non-SSO Sign-in Link`, plus the page icon. Property names (from the data-source schema):

| Property                                                                                                                                                                                                                    | Type    | Notes                                                                                                                                                                                                                                                                       |
| --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Software`                                                                                                                                                                                                                  | title   | App name. The exact schema key carries a leading zero-width (BOM) character — copy the key from the fetched schema rather than typing it.                                                                                                                                   |
| `Description`                                                                                                                                                                                                               | text    | **Purpose of the app ONLY.** See rule below.                                                                                                                                                                                                                                |
| `Active Status`                                                                                                                                                                                                             | select  | Active / Cancelled / Re-Evaluate / Active but will not be renewed / Proof of Concept — describes the **tool**, not the integration. Default `Active`; `Proof of Concept` when the intake form shows no approved ZIP request                                                 |
| `Login Method`                                                                                                                                                                                                              | select  | Okta SSO (SAML) / Okta SSO (OIDC) / Google OAuth / Github Auth / Local Auth                                                                                                                                                                                                 |
| `Provisioning Method`                                                                                                                                                                                                       | select  | SCIM / JIT (Just-in-Time) / Custom Workflow / Manually                                                                                                                                                                                                                      |
| `Provisioning Status`                                                                                                                                                                                                       | select  | SCIM Complete / JIT Complete / Available / JIT Available / Need to purchase / Unsure / Unavailable / Not Necessary / In Progress — **`In Progress` at draft; at finalize `JIT Complete` or `SCIM Complete`, matching `Provisioning Method`** (there is no plain `Complete`) |
| `SSO Status`                                                                                                                                                                                                                | select  | Complete / In Progress / Available / Need to purchase / Unsure / Unavailable — **`In Progress` at draft, `Complete` at finalize**                                                                                                                                           |
| `Managed via Opal?`                                                                                                                                                                                                         | select  | Yes / No / Partial / N/A / Revisit                                                                                                                                                                                                                                          |
| `SOX In-scope`                                                                                                                                                                                                              | select  | Unsure / Yes / No — **`Yes` when the form's sensitive-information answer includes financial or payment data**; any other answer (including _None / not applicable_) → `No`; blank answer → `Unsure`                                                                         |
| `IAM Engineer` / `Service Owner` / `Tool Admin`                                                                                                                                                                             | person  | JSON array of Notion user IDs                                                                                                                                                                                                                                               |
| `Vendor Contact`                                                                                                                                                                                                            | text    |                                                                                                                                                                                                                                                                             |
| `Non-SSO Sign-in Link`                                                                                                                                                                                                      | url     | The app's own sign-in URL, if known                                                                                                                                                                                                                                         |
| `Approved Data Classification`, `Approved AI *`, `Escalation Team`, `Business Owner (…)`, `Invitation Approvers`, `Login Method 1`, `Email Switch *`, `Provisioning Portal`, `User-facing Catalog Entry`, `UPDATED FOR KR9` | various | **Archaic — leave blank.** The form's sensitive-data answer feeds `SOX In-scope`, not `Approved Data Classification`                                                                                                                                                        |

### Property rules (learned corrections)

- **Description = purpose only.** State what the app _is/does_ in a sentence. Do **not** restate anything already captured by another field — no login method, SSO/OIDC, provisioning, or RBAC mechanics. Those live in `Login Method`, `Provisioning Method`, and the body's Okta Config section.
  - Good: `IPRO Legal Hold — legal hold and matter-management platform (legalhold.one).`
  - Bad (redundant tail): `… Access via Okta OIDC SSO; RBAC roles are driven by OIDC group claims.`
- **`Managed via Opal?` = Partial** when only some groups are requestable in Opal (e.g. role groups requestable but the `App-<App>-Users` SSO access group is assigned in Okta and _not_ requestable).
- **Never fabricate.** `Vendor Contact` comes from the intake form's vendor contact(s). `SOX In-scope` is derived from the form's sensitive-information answer: financial or payment data → `Yes`; anything else → `No`; blank → `Unsure`. `person` fields need real Notion user IDs — resolve via `notion-get-users` (by email) and set as a JSON array of IDs, e.g. `["<uuid>"]`.
- **People fields come from the ITIAM intake ticket** (see `okta-app-integration` Stage 0), not from the Terraform. Resolve each email to a Notion user ID via `notion-get-users`.
  - **`IAM Engineer`** = the ITIAM task's **`assignee`**. If the task is unassigned, **surface that and ask the person running the skill for the engineer's email** — don't fall back to the current user or to PR authorship. PR/branch authorship (e.g. `sam.ayoko/...`) is corroborating evidence only; **if it disagrees with the assignee, call out the mismatch** rather than silently picking one.
  - **`Service Owner`** = the form's _business owner / primary stakeholder_ email. The Opal approver is **not** a substitute — approvers can be delegates.
  - **`Tool Admin`** = the form's _technical point of contact_ email.
- **Flag inferences.** If a property is inferred rather than confirmed (e.g. `Provisioning Method = JIT` inferred from an OIDC group-claim app with no SCIM), set it but tell the user it's an inference to confirm with the vendor/service owner.

## Page body

Follow the template's section structure, resolving the `[Note to IAM Engineer …]` bracket placeholders into real content (never ship the brackets). Use toggle-heading syntax `## Heading {toggle="true"}` with **tab-indented** children. Do not put the page title in the content.

Include these sections (**skip Processes and Troubleshooting** — per instruction, don't create the `[Appname] - [Process]` / `[Appname] - [Troubleshooting]` child pages or the template button):

1. **Provisioning Instructions** `{toggle="true"}`
   - **Step 1** — user requests the relevant group(s) in Opal. List the actual requestable group names. Note any access group that is assigned in Okta but _not_ requestable in Opal. If an Opal access rule grants a group automatically (by department, pod, pillar…), say so here too — "members of X receive Y automatically".
   - **Step 2** — the real provisioning path: SCIM (Okta provisions downstream) / JIT (account created on first login; roles from group claim) / Manual (who creates it). Keep only the branch that applies.
2. **De-provisioning Instructions** `{toggle="true"}` — removal from group(s) and the resulting downstream effect (SCIM deprovision / claim drop on next login / manual).
3. **Privileges and Escalation Paths** `{toggle="true"}` — IT Support → Escalation Path 1 (IAM) → Escalation Path 2 (Service Owner), each tailored to the app.
4. **Okta Config Documentation** `{toggle="true"}` — point at the Terraform (`apps/<app>/`), and list app type, app ID, redirect/SSO URIs, grant/response types, token auth, consent, auth policy, groups claim, and the Opal location + approver.

## After each pass

Report the page URL and explicitly list what was left blank or inferred so the user can finish it (an unresolved person field such as an unassigned IAM Engineer, SOX status, any inferred Provisioning Method, and — after the draft pass — everything deferred to finalize).

Related: `okta-app-integration` (moderator), `okta-app-terraform-pr`, `okta-app-opal-pr`. Worked example anyone can open: [the RevealHold catalog page](https://app.notion.com/p/3a42efb5c25a81e49f72fd204701c6c8) — a finalized Stage 4 result — backed by it-eng-iam-okta-terraform#1094 and platform-configs#42746.
