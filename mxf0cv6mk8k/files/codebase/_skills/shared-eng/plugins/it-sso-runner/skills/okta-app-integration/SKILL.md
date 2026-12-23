---
name: okta-app-integration
description: This skill should be used when someone in IT provides a Jira intake-form URL for a new SSO/app integration (an ITIAM ticket on fairewholesale.atlassian.net), or wants to "integrate an Okta app", "onboard an app to Okta and Opal", "add a new SSO app", or asks about the end-to-end flow for onboarding an application to Faire's Okta/Opal IAM stack. This is the entry point and moderator — it reads the intake form, drafts the Notion catalog page first (the access gate), confirms the build path with the technician, then drafts the whole PR series at once through the worker skills — `okta-app-terraform-pr` (the Okta PR) and `okta-app-opal-pr` (the Opal PRs) — merges it in order, finalizes the page with `okta-app-notion-docs`, and keeps the Jira ticket current.
metadata:
  id: b0849c6b-6ad1-4bd5-beba-5a1e6207e9fd
  product_area: IT_IAM
  version: 5
---

# Okta App Integration at Faire — the moderator

**This work normally starts with a Jira intake-form URL** handed over by an IT technician — e.g. `https://fairewholesale.atlassian.net/browse/ITIAM-6485`. Read the form first (Stage 0); it carries the app name, contacts, provisioning method, approvers, requesting audience, role model, and the SSO documentation that decides _how_ the app gets built.

This skill doesn't cut PRs or write Notion pages itself. It reads the intake, runs the gates, and hands each deliverable to the worker skill that owns it:

| Stage | What                                                                                                                                                                                                                                                                                          | Skill                                        |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------- |
| 0     | **Intake** — read the Jira form and the SSO doc; form a provisional build-path call                                                                                                                                                                                                           | **this skill** (below)                       |
| 1     | **Draft the Notion catalog page** — created _now_, statuses `In Progress`; **this is the access gate** — then (this skill) label the Jira ticket `sso-runner` and post milestone comment 1                                                                                                    | `okta-app-notion-docs` (draft pass)          |
| 2     | **Confirm the build path, then draft the whole PR series at once** — the Okta PR (built in Terraform with SSO parameters asked for first, or built in the Okta UI and imported) and every Opal part, numbered `[n/N]` in merge order; then (this skill) one Jira comment listing the PR links | `okta-app-terraform-pr` + `okta-app-opal-pr` |
| 3     | **Merge the series in order** — each PR only after the one before it has merged and applied; milestone comment 2 (this skill) once the last Opal part has applied                                                                                                                             | `okta-app-terraform-pr` + `okta-app-opal-pr` |
| 4     | **Finalize the Notion page** — `SSO Status` → Complete, `Provisioning Status` → JIT/SCIM Complete, final groups and config; tech confirms; milestone comment 3 (this skill)                                                                                                                   | `okta-app-notion-docs` (finalize pass)       |

**The order is load-bearing** in two places. The Notion draft comes _before_ any Terraform because creating it is how we know the technician is allowed to run this at all (Stage 1). And while every PR is **drafted** together, they **merge** in a fixed order — Okta, then Opal approvers + app tile, then Opal groups, then Opal access rules — because each later stack looks the earlier one's objects up **by name in the live system** (Opal resolves the Okta app and groups from the live Okta org; `opal-okta-groups` and `opal-config` resolve each other from live Opal). A later PR's plan fails until the one before it has applied (on the UI-first path the Okta objects already exist, so the first Opal part can plan green early — after confirming no other active Okta app shares or begins with its label, because the label lookup silently binds the first match — and it still merges after the import).

## How far these skills go — and where the technician takes over

The goal is to get each PR **as close as possible to correct from what's immediately available** — the Jira intake form and the vendor's SSO documentation — and then hand it to the technician to verify. Two things follow, and every worker skill inherits them:

- **Every PR is opened as a draft** (`gh pr create --draft`), Okta and Opal alike, and **all of them in one pass** so the technician reviews the whole integration at once. Never mark one ready for review unless the technician explicitly asks. Even when the SSO doc spells out every step, a human reviews the PRs before they go anywhere.
- **Some values cannot be deduced — only asked for.** Audience / entity ID, ACS and redirect URLs, sign-out URLs, tenant-specific subdomains exist only inside the vendor's admin console. On the build-in-Terraform path the Okta worker **asks the technician for them before writing any code**. If the technician would rather see the PR first, it uses explicit `INSERT_…` placeholders (e.g. `https://INSERT_SSO_REDIRECT_URL`), opens the draft, and asks for the real values straight away — nothing merges with a placeholder in it. Anything else templated (a pattern from a similar app) goes in a `> [!IMPORTANT] Values to verify` callout in the PR body — what the value is, where it came from, and how the technician confirms it.

The technician's job is review and confirmation; the skills' job is to make that review short.

## Repos

| Repo                    | GitHub                            | Default local clone — confirm the tech's actual path | Owned by                |
| ----------------------- | --------------------------------- | ---------------------------------------------------- | ----------------------- |
| Okta Terraform          | `Faire/it-eng-iam-okta-terraform` | `~/it-eng-iam-okta/it-eng-iam-okta-terraform`        | `okta-app-terraform-pr` |
| Platform configs (Opal) | `Faire/platform-configs`          | `~/platform-configs`                                 | `okta-app-opal-pr`      |

The clone paths are defaults from one machine, not facts. **Confirm where the technician's clones actually live during Stage 0** (a quick `ls`, or ask) and pass the real paths to the worker skills — every path in the workers assumes these defaults and must be adjusted if theirs differ. Repo conventions live in the worker skills; this skill only needs to know where the deliverables land.

---

## Stage 0 — Intake

### Fetch the form

Use the Atlassian MCP `getJiraIssue` with `cloudId: "fairewholesale.atlassian.net"`, the issue key, `responseContentFormat: "markdown"`, and `fields` covering at least `description`, `attachment`, `comment`, `issuelinks`, `labels`, `assignee`. Read the comments with `listJiraIssueComments` (same `cloudId`, the issue key, `responseContentFormat: "markdown"`; page with `startAt` until `isLast`) — current builds of `getJiraIssue` return only the comment count, and older ones embed at most 20. **The form lives in the `description` field** — the rest of the issue is mostly unused custom fields; ignore them.

**Name the session.** As soon as the form gives you the app name, rename the Claude session to **`<App> - IT-SSO runner`** (e.g. `Gumloop - IT-SSO runner`) so a technician running several integrations can tell the sessions apart in the sidebar. In the Claude desktop app call the session tool `set_session_title` with `session_id: "self"` and that title — do it from the main session, not from a subagent, which can't rename the session it runs in. In the terminal CLI there is no such tool: tell the technician they can run `/rename <App> - IT-SSO runner`. If no rename tool is available, skip this silently; it's cosmetic and never gates anything.

What identifies one of these tickets:

- Project **ITIAM** ("IT IAM"), issue type **Task**, labels **`NewSSOIntegration`** + **`iam-intake`** — plus **`sso-runner`** once Stage 1 has run on it. A ticket is a **re-run** if it carries `sso-runner` **or** its comments already contain the comment-1 marker "via the IT SSO Runner" (the label edit is non-fatal, so the comment is the fallback signal): find the existing Notion draft page rather than creating a second one
- Summary `IAM - New SSO / App Integration Form`; description begins `Form: IAM - New SSO / App Integration`
- Usually a child (Parent-Child link) of an **ITSD** service request titled `<Office> | <Requester> | New SSO App Integration` — the requester-facing ticket, which carries a copy of the same form. The ITIAM task is the one you work.
- The description ends `Any attachments are on the form and on this ticket.` — check the ticket's `attachment` array (often empty).

The form has **three sections**. Answers can be blank — never invent a value for a blank field; note it and ask the technician.

### Where each answer goes

#### New application information

| Form question                                                              | Destination                                                                                                                                                                                                                    |
| -------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Name of the application                                                    | Okta app `label`; Notion `Software`                                                                                                                                                                                            |
| Brief overview / purpose within Faire                                      | Notion `Description` (**purpose only** — see the docs skill)                                                                                                                                                                   |
| Faire email of the business owner / primary stakeholder                    | Notion **`Service Owner`** — the authoritative source                                                                                                                                                                          |
| Faire email of the technical point of contact                              | Notion `Tool Admin`; the person you set the app up with                                                                                                                                                                        |
| Faire internal channel IT Support can escalate to (e.g. `#it-iam-private`) | Notion body → Privileges and Escalation Paths                                                                                                                                                                                  |
| Point(s) of contact at the application's company                           | Notion `Vendor Contact`                                                                                                                                                                                                        |
| Target timeline / deadline + business need                                 | Scheduling only; call the date out if tight                                                                                                                                                                                    |
| Type of sensitive information stored (select)                              | Notion `SOX In-scope`: financial / payment data → `Yes`; anything else → `No`; blank → `Unsure` (`Approved Data Classification` is archaic — leave it blank). Also the primary input to the **risk-tier classification** below |
| How many users expected                                                    | Sizing context only                                                                                                                                                                                                            |
| **Approved to onboard in ZIP?** + link to the ZIP request                  | Notion `Active Status`: `Yes` + link → `Active`; `No` / blank / no link → **`Proof of Concept`**, and flag it to the technician — the tool isn't procured yet, so the integration proceeds as a PoC                            |

#### SSO information

| Form question                                              | Destination                                                                                                     |
| ---------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------- |
| **URL to the vendor's SSO setup documentation**            | **Fetch and read it** (next section). It decides protocol, build path, and supplies the literal Okta app values |
| Supports SCIM?                                             | Notion `Provisioning Method`; whether push groups / `okta_push_group` are in scope                              |
| If not SCIM, which provisioning method (e.g. Just-in-time) | Notion `Provisioning Method`                                                                                    |

#### Opal information

| Form question                                                                                                                                                                           | Destination                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Who should have visibility to request this app in Opal                                                                                                                                  | `visibility_opal_group_ids` on the app tile (Opal Part A) and every group (Part B) — e.g. "Members of the IT Department" → `opal_group.dept_it.id` in `opal-okta-groups`, `local.moved_okta_group_ids["opal_group.dept_it"]` in `opal-config`; the Opal skill's _Visibility_ table has the handles                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| Emails of the approver(s) — may be several                                                                                                                                              | `opal_owner.<app>_approvers` with one `data.opal_user.<first_last>` per email                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| Auto-grant criteria — "Are there specific user-attributes/criteria (e.g., pillar, team, department) that should automatically grant people access?" + "Please specify these attributes" | **Opal access rules** in `access_rules.tf` (Opal Part C, drafted in Stage 2 with the rest of the series): append the app's access or role group to the existing rule for that Okta user tag value — the Opal skill's _Tag keys in use_, re-checked against `access_rules.tf` at run time, is the key list, and its _Which group a rule grants_ table picks the group per topology; create a rule only if none exists for a value the tech has confirmed — if the form's phrasing matches no known key/value, the tech names the tag (never invent one). Not Okta group rules. An all-employee grant is never applied from the form alone — the tech confirms it and gets IAM-team buy-in first (see the Opal skill).                                                                                                           |
| Role mappings — "Do different users or teams need specific roles or permissions within the app?" + "Please describe how these roles should be mapped"                                   | Okta group(s) per role (the Okta PR) — set and names from the Okta worker's _How many, and what they're called_ table: `App-<App>-<Role>` normally; for SCIM push, `Push-<App>-<Role>` plus either a matching `App-<App>-<Role>` (Opal topology 2) or a single `App-<App>-Users` (topology 3); and the vendor's mandated name verbatim whenever its claim/role mapping requires one (that wins over both conventions) — then, for each mapping statement, an Opal access rule granting that role's group (the module the Opal skill's _Which group a rule grants_ table picks for the topology) to the named attribute (Opal Part C). "Everyone else gets X" is never translated on its own — the Opal skill has the tech say what it means. "Requesting X manually through Opal" → that group stays requestable with no rule. |

**The three Notion people fields all come from this ticket** (details in `okta-app-notion-docs`):

| Notion field    | Source                                                      |
| --------------- | ----------------------------------------------------------- |
| `Service Owner` | Form → _business owner / primary stakeholder_ email         |
| `Tool Admin`    | Form → _technical point of contact_ email                   |
| `IAM Engineer`  | The ITIAM task's **`assignee`** field — not a form question |

If the task is **unassigned** (`assignee: null`, as on ITIAM-6496), **surface that and ask the person running the skill for the engineer's email** — don't fall back to the current user or to PR authorship. PR/branch authorship is corroborating evidence only; if it disagrees with the assignee, call out the mismatch rather than silently picking one.

### Read the SSO documentation and form a provisional build-path call

Fetch the vendor's SSO doc URL before anything else is drafted — public vendor docs via `WebFetch`; a Google Doc via the Docs MCP; a Confluence page via the Confluence MCP; an attachment via the ticket's `attachment` array. Extract:

1. **Protocol** — SAML vs OIDC. Picks the module (`faire_okta_saml_app` vs `faire_okta_oauth_app`) and the Notion `Login Method`.
2. **Middleware / identity broker** — look for **WorkOS**, Auth0, Descope, Frontegg, Stytch, SSOReady, or any "connect your IdP through the _vendor's_ admin portal" flow. Quote the wording that indicates it.
3. **The literal Okta values** — app type/template, sign-in and sign-out redirect URIs, initiate-login URI, grant types, client auth method, groups claim filter / attribute statements, NameID format, ACS/SSO URL, audience. Protocol-level values (grant types, client auth method, NameID format, claims) go straight into `main.tf`; the tenant-specific ones (ACS/SSO URL, audience, redirect URIs) only **prefill the Stage 2 SSO-parameter ask** for the technician to confirm — they never go in unconfirmed.
4. **What the vendor needs back** — client ID/secret, Okta domain, metadata URL, cert — and _how_ it's delivered (self-serve admin portal vs "send to vendor support").
5. **Roles / groups / provisioning** — named groups, group-claim mapping, SCIM vs "roles propagate on next sign-in" (JIT).

Then form a **provisional** call — it gets confirmed with the technician at the start of Stage 2 and is never acted on silently:

- **UI-first, then import** — when the doc **has no explicit SAML or OIDC configuration steps**, or it is **explicit that SSO runs through a middleware like WorkOS**. The app gets stood up in the Okta Admin UI (far faster than round-tripping Terraform against a middleware's setup flow), then Terraform **adopts** it via `import` blocks. Procedure: `okta-app-terraform-pr/references/ui-first-import.md`.
- **Build in Terraform** — when the doc gives concrete Okta SAML/OIDC steps for a direct Okta ↔ vendor integration.

**Cross-check the doc against the form.** If the form says "no roles" but the doc describes group/role claim mapping (or the reverse), that's a real discrepancy — surface it and confirm with the technician before anyone proposes a group set.

### Classify the risk tier → sign-on policy

Every app gets one of `_core`'s device-trust sign-on policies, chosen by the app's risk tier per the [Okta Application Risk Matrix](https://app.notion.com/p/1c72efb5c25a8071b27af982d9d32fb6). Classify from two inputs — the form's _sensitive information_ answer and what the SSO doc shows the app **is** — and write the tier and the evidence down; they go into the Okta PR body's **authentication policy** item (see `okta-app-terraform-pr`, _The PR (draft)_).

| Tier       | Matrix criteria                                                                                                                | Typical evidence                                                                                                                                                                                                | Policy key                 |
| ---------- | ------------------------------------------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------- |
| **Low**    | No sensitive PII, company IP, or financial data                                                                                | Form: _None / not applicable_; doc: end-user productivity / collaboration tool (Figma, PagerDuty, Atlassian)                                                                                                    | `device_trust_low_risk`    |
| **Medium** | Sensitive PII, non-public company info (contracts, internal reports), financial data (budgets, revenue)                        | Form: Sensitive PII / Confidential / Financial or Payment / MNPI / Privileged Legal; doc: HR, finance, CRM, source-code hosting (Workday, GitHub, Salesforce)                                                   | `device_trust_medium_risk` |
| **High**   | Administrative access to a sensitive system (IdP, cloud console, data warehouse, MDM) or elevated / write access to company IP | Form: Security Credentials / Security-Critical Code, or the app _is_ infrastructure; doc: admin console for production systems, IdP, cloud, data platform (AWS, Faire Admin, Okta Admin, Snowflake, Jamf Admin) | `device_trust_high_risk`   |

Rules: the **higher** of the two inputs wins — a _None_ form answer doesn't make an AWS console Low. A **blank** sensitive-information answer → propose **Medium** (the modal choice across existing stacks) and list the tier under _Values to verify_. An in-app role called "Administrator" doesn't by itself make the app High — High is about what the _system_ reaches, not what the role is named. The special policies — `allow_access_before_start_date` (pre-hire onboarding tools), `faire_mobile`, `device_trust_high_risk_cloudflare_ztna` — are never derived; the technician picks them explicitly when they apply. Present the tier as a proposal with its evidence; the technician confirms it along with the rest of the PR.

_Worked example:_ ITIAM-6496 links `docs.revealdata.com/reveal-hold-new/docs/integrate-with-okta-1` — **OIDC, no middleware**: Okta web app, sign-in `https://legalhold.<one|eu>/signin-mt-oidc`, sign-out `https://legalhold.<one|eu>/signedOut`, groups claim `groups` **Starts with** `IPRO Legal Hold -`, seven named role groups, roles propagate on next sign-in (JIT), client ID / secret / Okta domain sent to vendor support. Those are exactly the values in `apps/revealhold/main.tf`. → Terraform path. Risk tier: the mock form's sensitive-information answer is _None / not applicable_ and the doc describes an end-user tool with no administrative reach into Faire systems → **Low** → `device_trust_low_risk`.

---

## Stage 1 — Draft the Notion catalog page (this is the access gate)

Create the app's page in the Notion **Apps & Services Catalog** _now_, before any Terraform, using `okta-app-notion-docs` in its **draft** pass. **Existing page first.** `okta-app-notion-docs` always searches the catalog for a page whose `Software` matches the app name before it creates one: if found, it updates that page (never downgrading a status) and you reuse its URL; if not, it creates the page exactly as on a first run — the search is a lookup, not a prohibition, so a deleted or renamed page can't stall the run, and a lost label can't produce a duplicate. A re-run flagged in Stage 0 (label or comment-1 marker) changes only the ticket side: the label edit below still runs — it adds `sso-runner` only if missing, **writing back every existing label plus the new one exactly as described there** (a re-run detected from the comment alone means the first run's label edit failed; this is where it gets repaired) — and comment 1 follows the double-post rule under _Jira comments_. Two reasons the page comes first:

1. **It is the hard check.** Only people with edit access to the catalog should run this workflow, and Notion enforces that itself: the first **write** to the catalog — the page create, or the update of an existing page found by the search — runs as the technician, so if it fails with a permission error, **stop here** — they don't have the access this process requires and none of the later stages should be attempted. A successful search is not the check (read access is enough to find a page); the write _is_ — so on an existing page the docs worker **always issues the update call** — writing the statuses (In Progress, or a completed value unchanged) even when nothing changes — because Notion checks edit permission on the call, not on the diff. There is no softer pre-check in the Notion API.
2. **The row exists while work is in flight.** IT can see the integration is underway, who owns it, and who is doing it.

On a page you **created**, populate everything the intake form and SSO doc already tell you — name, purpose, Service Owner, Tool Admin, IAM Engineer, vendor contact, `SOX In-scope`, `Login Method`, `Provisioning Method`, and `Active Status` (`Active` by default; `Proof of Concept` if the ZIP request isn't approved) — and set **`SSO Status` = `In Progress`** and **`Provisioning Status` = `In Progress`**. On an **existing** page, fill only the properties that are empty and leave filled ones alone (they may be finalized or hand-corrected), and set each status to `In Progress` **unless** it already reads `Complete`, `JIT Complete` or `SCIM Complete` — a completed status is never downgraded, but any other value (empty, `Available`, `Need to purchase`, `Unsure`, `Unavailable`) does move to In Progress — those describe the app before anyone integrated it, and this run supersedes them. Leave what isn't known yet (final groups, `Managed via Opal?`) for Stage 4. **Keep the page URL** — Stage 4 updates this same page; never create a second one.

**Then label the ticket.** As soon as the draft page exists, add the label `sso-runner` to the ITIAM task with the Atlassian MCP `editJiraIssue` (`cloudId: "fairewholesale.atlassian.net"`, the issue key, and `fields` containing `labels`). Jira replaces the whole `labels` array on edit, so write back every label you read in Stage 0 (`NewSSOIntegration`, `iam-intake`, and anything else already there) **plus** `sso-runner` — never the new label alone. The label marks the ticket as being handled by this runner; if it is already present, leave the ticket as is. If the edit fails on permissions, say so and carry on — the label is a marker, not a gate. Mention it in the Stage 1 summary next to the page URL.

**Then post milestone comment 1.** With the page URL in hand — whether or not the label edit succeeded — add a comment to the ITIAM task with the Atlassian MCP `addOrEditJiraIssueComment`, no `commentId` (`addCommentToJiraIssue` in older builds; same `cloudId`, `issueIdOrKey`, `commentBody` = the text below, `contentFormat: "markdown"`):

> SSO integration for **[App]** initiated by **[Technician]** via the IT SSO Runner on [start date, YYYY-MM-DD]. Notion catalog page: [page URL] (`SSO Status` = [current value] / `Provisioning Status` = [current value]). Target: complete within 10 business days — by [due date]. Next: the Okta and Opal PRs.

[start date] is today on a first run; it is what later sessions read back to keep the clock (see _Business-day clock_ below), so write it as an ISO date.

Read the two status values back from the page after the write — on a first run they are In Progress; on a re-run against an already-finalized page they are whatever the page says, and the comment must not claim otherwise.

[Technician] is the `IAM Engineer` resolved in Stage 0 — the task assignee, or, if the task was unassigned, the email the person running the flow gave you. If the person running the flow is someone else, ask which name the comment should carry rather than picking one. If it is still unresolved when the draft page exists, ask for it now and post comment 1 once you have it — never with [Technician] blank or guessed. This is the first of three milestone comments; the rules they share are under _Jira comments_ below.

---

## Stage 2 — Confirm the build path, then draft the whole PR series

### Re-run or resumed session: find the existing series first

On a ticket Stage 0 flagged as a re-run, do this **before anything else in Stage 2**. Collect the PRs already cut for it: the URLs in earlier PR-link comments, plus `gh pr list -R Faire/it-eng-iam-okta-terraform --state all --search "[App] in:title"` and the same for `Faire/platform-configs` — keeping only titles that match `[n/N] [App]:` exactly or that a PR-link comment on this ticket names, and listing any other match to the technician instead of slotting it. If `[1/N]` is already open or merged, skip the build-path confirmation, the SSO-parameter ask and the Rockstar-JSON wait below: the path, values and names are in that PR's `main.tf`.

Reuse every PR that is open or merged and keep its `[n/N]`. For a slot whose PR was closed without merging, ask the technician why before re-cutting it; on their go, reopen it (`gh pr reopen`) if its branch is intact, otherwise cut it on a fresh branch (`…-<n>-groups-2`). For each re-cut or newly cut slot, replace that slot's line in every body's _Merge order_ block, update its successor's blocked-on link, and post one PR-link comment for just those. If nothing new is cut, post nothing.

### First: confirm the build path with the technician

Before drafting **any** code — right after the Notion draft exists — put Stage 0's provisional call to the technician and wait for the answer. Say what you saw and what it implies, e.g. _"The vendor doc has no explicit Okta SAML/OIDC steps and describes SSO set up through WorkOS. That means the app should be built in the Okta Admin UI and then imported into Terraform. Is that right?"_ Don't proceed on either path until they confirm.

**If the confirmed path is build-in-Terraform, collect the SSO parameters next.** The Okta worker lists them by protocol (ACS URL — which is also the recipient and destination URL unless the technician explicitly says otherwise, so those two are never asked for — audience / entity ID, redirect URIs, sign-out URL, …) under _SSO parameters — ask first, placeholders only on request_. Ask for them in one message, prefilling anything the SSO doc states literally for the technician to confirm, and offer the alternative: draft the PR now with explicit `INSERT_…` placeholders and fill them in afterwards. Whatever they choose is passed to the worker; on draft-first, make sure it prompts for the real values as soon as the draft is open and that none remain when the PR is marked ready or merged. (An obvious WorkOS / middleware integration is the UI-first path — the values come from the Rockstar JSON and this step doesn't apply.)

On the **UI-first path**, wait for the technician's Rockstar JSON (app + every GUI-created group) before drafting anything — the import PR is built from it, and every Opal part must use the import PR's `main.tf` names character for character (the JSON's names, except for a deliberate relabel made in that PR).

### Settle the Opal questions before numbering

Part C exists only if a statement ends as a rule, and that can hinge on answers only the technician has. Before fixing N, put every open Opal question to them in one message: a blank approver field, an audience that matches no handle, the group topology, which role an auto-grant criterion means, each "Everyone else gets X" (a)/(b), any all-employee grant, any tag value not already in `access_rules.tf` (the Opal skill says how each is decided). If they want the drafts before answering (a blank approver field is the exception — Part A can't be drafted without at least one approver email), include Part C whenever a statement could still end as a rule — any auto-grant criterion, or any role-mapping statement other than "Requesting X manually through Opal", which is always no rule — and list the open items under _Values to verify_; if Part C then turns out empty, follow the Opal skill's _Variants_ (close it, renumber, one-line comment).

### Then plan the series

Every PR this integration needs is drafted **now, in one pass** — the technician reviews the whole integration at once instead of waiting a day per merge. Work out the series before opening anything; the number on each PR is its **merge order**:

| #   | PR                                                    | Repo / stack                            | Present when                                                                                                                                                    |
| --- | ----------------------------------------------------- | --------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | Okta app stack (build path) or Okta import (UI-first) | `it-eng-iam-okta-terraform`             | always                                                                                                                                                          |
| 2   | Opal approvers + app tile (Part A)                    | `platform-configs` / `opal-config`      | unless the app tile already exists (then drop it and renumber); app tile only when an existing approvers owner is reused                                        |
| 3   | Opal groups (Part B)                                  | `platform-configs` / `opal-okta-groups` | always                                                                                                                                                          |
| 4   | Opal access rules (Part C)                            | `platform-configs` / `opal-config`      | only when at least one auto-grant or role-mapping statement ends as a rule once the questions above (_Settle the Opal questions before numbering_) are answered |
| N   | Okta remove import blocks (cleanup)                   | `it-eng-iam-okta-terraform`             | UI-first only — **cut after #1 applies** (it deletes a file that only exists once #1 merges); it takes the last number                                          |

So a build-path integration with access rules is `[1/4]`…`[4/4]`, one without is `[1/3]`…`[3/3]`, and a UI-first one with access rules is `[1/5]`…`[5/5]` with `[5/5]` cut later. Each part's contents and why it waits on the one before live in `okta-app-opal-pr`.

### Then draft every PR

1. Invoke `okta-app-terraform-pr` with the intake facts, the SSO-doc extraction, the SSO parameters the technician gave (or their draft-first choice) or the Rockstar JSON, the Notion page URL, the confirmed path, and its series position (`[1/N]`). It opens the Okta PR:
   - **Build in Terraform** — a new discrete app stack under `apps/<app>/`: module block from the SSO parameters the technician gave (the SSO doc's literal values prefilled and confirmed, or `INSERT_…` placeholders on draft-first), the sign-on policy from the Stage 0 risk tier, the proposed group set (count + names per convention, roles from the form/doc).
   - **UI-first, then import** — the stack built from the Rockstar JSON with `import` blocks. As soon as the app JSON is in hand, hand it to `okta-app-notion-docs` (draft-pass update) to set the Notion draft's `Login Method` / `Provisioning Method` — the Notion write stays with the docs worker.
2. **In the same pass**, invoke `okta-app-opal-pr` with the intake form's _Opal information_ (approver emails, requesting audience, roles, and the auto-grant / role-mapping statements), the Okta app label and group names from step 1, exactly as written in the Okta PR's `main.tf` (on UI-first that mirrors the Rockstar JSON except for a deliberate relabel, and `main.tf` wins), and each part's series position. **Do not hand-roll Opal config from this skill.** The worker owns the two Opal stacks, the three group topologies, module versions, `[TOOL] [Role]` friendly names, visibility handles, nesting, catalog mappings, access rules, and each part's body.
3. Once the batch is open, **fill each body's _Merge order_ block with the real links**, in both repos (`gh pr edit <n> -R Faire/<repo> --body-file …`) — the numbers aren't known until the PRs are open.
4. Post **one** PR-link comment on the ITIAM task listing every PR that opened in this pass (_Jira comments_ below), and give the technician the same list. If a slot couldn't be opened, say so; when it is cut later it gets its own PR-link comment like any later batch.

### The PR series

Every PR in the series follows the same convention, so the merge order is obvious from the title alone and from any PR's body:

- **Title:** `[n/N] [App]: [what]` — e.g. `[1/4] Ververica Datastaging: Okta app stack`, `[2/4] Ververica Datastaging: Opal approvers + app tile`, `[3/4] Ververica Datastaging: Opal groups`, `[4/4] Ververica Datastaging: Opal access rules`.
- **Body opens with the _Merge order_ block** — every PR in the series, in order, linked, with this one in bold:

  ```markdown
  **Merge order** — [App] (ITIAM-1234). Merge each PR only after the one before it has merged **and applied**.

  1. Faire/it-eng-iam-okta-terraform#1341 — Okta app stack
  2. **Faire/platform-configs#50286 — Opal approvers + app tile ← this PR**
  3. Faire/platform-configs#50287 — Opal groups
  4. Faire/platform-configs#50288 — Opal access rules
  ```

  Each line uses that PR's own `[what]` from its title (e.g. `Opal app tile` when an existing approvers owner is reused). On the UI-first path the cleanup slot reads `N. Okta remove import blocks — opened after 1 applies` until it exists; add its link to every body when it is cut.

- **Every PR after the first** carries a blocked-on callout naming its predecessor and the one-sentence reason (the worker skills give the wording). Its draft plan is expected to fail until that predecessor applies (UI-first Part A excepted — see `okta-app-opal-pr`).

---

## Stage 3 — Merge the series in order

Opening the drafts isn't the end. Once the technician has reviewed the series and marked PRs ready, **drive the series to merged-and-applied, one PR at a time, in number order** rather than waiting to be asked. For each PR:

- **Its predecessor has merged and applied** — merged is not applied; every later stack keys off the live state. Never merge out of order, even when a later PR is green and approved first.
- **Keep the series in sync.** If review changes the Okta app label or any group name or role on `[1/N]`, update every Opal part that names it (`okta_app_name`, `okta_group_name`, `moved_okta_group_names`, friendly names, the access tables) before the next part merges.
- **Re-plan if needed.** A PR drafted before its predecessor applied has a failed plan; refresh its branch with `origin/main` after that apply, which re-plans it — or push an empty commit when the merge brings nothing in (`okta-app-opal-pr`, _Merging the series_) — and read the fresh plan before merging.
- **Required checks only**, and the PR's own plan compared to its _Plan expectations_ — the worker skills list the required checks per repo. Anything genuinely unexpected goes to the technician before merge, not after.
- Review comments addressed and re-pushed; tell the technician what changed.
- **Merge only on the technician's explicit go.** Merging changes live Okta or Opal; it's theirs to authorize. Never enable auto-merge.
- **Confirm the apply completed** before moving to the next number.

UI-first: once `[1/N]` (the import) has applied, have `okta-app-terraform-pr` open the cleanup PR as `[N/N]`, add its link to every body's _Merge order_ block, and post its own PR-link comment. It merges last.

**When the last Opal part has merged and applied, post milestone comment 2** on the ITIAM task (`addOrEditJiraIssueComment`; rules under _Jira comments_ below):

> The Okta and Opal PRs for **[App]** have merged and applied (via the IT SSO Runner). [App] is live in Okta and requestable in Opal (groups: [requestable groups]). Documentation finalization is next. Day [N] of 10 business days (due [due date]).

Post it once. A UI-first cleanup PR still open doesn't hold this comment — the app is live and requestable as soon as the last Opal part applies.

---

## Stage 4 — Finalize the Notion catalog page → `okta-app-notion-docs`

Once the Okta PR and every Opal part have merged **and applied** (a UI-first cleanup PR still open doesn't hold this), run `okta-app-notion-docs` in its **finalize** pass against the page created in Stage 1: flip `SSO Status` to `Complete` and `Provisioning Status` to `JIT Complete` or `SCIM Complete` (whichever matches the provisioning method), set `Managed via Opal?`, and fill the body with the final requestable groups, Okta config, and Opal approver from the merged config.

**Then have the technician confirm the finalized page.** Show them the page URL and a short summary of what changed (statuses, `Managed via Opal?`, groups) and ask them to confirm it is correct — the finalize pass reads merged config, but the sign-off is theirs. Fix anything they flag and ask again. **Only after their explicit confirmation post milestone comment 3** on the ITIAM task (`addOrEditJiraIssueComment`; rules under _Jira comments_ below):

> Integration complete via the IT SSO Runner. **[App]** is live in Okta and requestable in Opal; the catalog page has been finalized and confirmed by **[Technician]**: [page URL]. Completed in [N] business days ([on target / N business days past the 10-day target]).

If a UI-first cleanup PR is still open, keep driving it to merged and applied under the Stage 3 rules; it needs no further milestone comment. Leave the ticket's status transition to the technician unless they ask you to do it.

---

## Business-day clock

The goal is for an integration to be **done within 10 business days** of the technician first running this on the ticket. Keep a light clock and remind them where they stand — one line, never a nag, never a gate.

- **Start date** = the day the runner was first initiated on this ticket. On a first run that is today; write it into milestone comment 1 (`… via the IT SSO Runner on YYYY-MM-DD`). On any later session read it back from comment 1. If comment 1 was never posted, fall back to the Notion catalog page's created time; if that is missing too, use today and say the clock was reset.
- **Business days** are Monday–Friday; ignore holidays. The start day is day 1; **due** is the 10th business day. Compute with this rather than by hand (it also handles a weekend start):

  ```bash
  python3 - "$START" "${TODAY:-$(date +%F)}" <<'EOF'
  import datetime as d, sys
  s = d.date.fromisoformat(sys.argv[1]); t = d.date.fromisoformat(sys.argv[2])
  while s.weekday() > 4: s += d.timedelta(1)          # a weekend start counts from the next Monday
  day = sum(1 for i in range((t - s).days + 1) if (s + d.timedelta(i)).weekday() < 5)
  due, n = s, 1
  while n < 10:
      due += d.timedelta(1)
      if due.weekday() < 5: n += 1
  state = "on track" if day <= 10 else f"{day - 10} business days past the 10-day target"
  print(f"Day {day} of 10 business days — due {due:%a %Y-%m-%d} — {state}")
  EOF
  ```

- **Where it shows up.** End every stage report to the technician with that one line — the Stage 1 summary, "series drafted", each "[n/N] merged and applied", the finalize summary — and the first message of any session that resumes a labelled ticket. Milestone comment 2 carries "Day N of 10 (due …)"; comment 3 carries "Completed in N business days" and whether that met the target.
- **Past the target:** say so plainly ("3 business days past the 10-day target") and carry on. Nothing escalates automatically; the technician decides what to do with it.

## Jira comments

Comments on the ITIAM task keep everyone watching it — the requester, the business owner, and IT — current. They are posted by this skill — or, when a worker skill is invoked without the moderator, by that worker following these same rules — with the Atlassian MCP's `addOrEditJiraIssueComment`, leaving out `commentId` so it adds a new comment (older builds of the MCP name it `addCommentToJiraIssue`): `cloudId: "fairewholesale.atlassian.net"`, `issueIdOrKey`, `commentBody`, `contentFormat: "markdown"`. There are two kinds.

### PR-link comments

**Whenever PRs are cut for the integration, post their links — one comment per batch, never one per PR.** That covers the Stage 2 batch (one comment for the whole series), the UI-first cleanup PR, and any other PR cut later for this ticket — a fix-forward PR, a part added after the fact, a closed PR cut again — each later batch getting its own comment. Keep the wording to exactly this — the `[n/N]` titles carry the rest:

```text
PRs related to Ververica Datastaging integration:

1. Okta - https://github.com/Faire/it-eng-iam-okta-terraform/pull/1341
2. Opal 1 - https://github.com/Faire/platform-configs/pull/50286
3. Opal 2 - https://github.com/Faire/platform-configs/pull/50287
4. Opal 3 - https://github.com/Faire/platform-configs/pull/50288
```

The header names the app as the PR titles do; keep the blank line under it. Each line is `<series position>. <label> - <url>`:

| PR                                                    | Label                                                                                                                              |
| ----------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------- |
| `[1/N]` — Okta app stack or Okta import               | `Okta`                                                                                                                             |
| Each Opal part                                        | `Opal 1`, `Opal 2`, `Opal 3` — counted across the Opal PRs in series order, so `Opal 1` is the groups part when Part A was dropped |
| UI-first cleanup `[N/N]`                              | `Okta cleanup`                                                                                                                     |
| A PR outside the numbered series (e.g. a fix-forward) | `Okta fix` or `Opal fix`, bulleted instead of numbered (`- Okta fix - <url>`)                                                      |

A closed PR cut again keeps its slot's label. A batch of one keeps the same header over a single line that still carries its series position — e.g. `5. Okta cleanup - https://github.com/Faire/it-eng-iam-okta-terraform/pull/1352` — unless it is a fix-forward, which stays a `- Okta fix - <url>` bullet. Number each line with its series position, not its place in the list, so a partial batch still shows where each PR sits.

A Markdown list counts up by one from its first number, so a batch whose numbers skip a position (a slot that couldn't be opened, a re-run that re-cuts slots 2 and 4) would show as `2.`, `3.`. For such a batch only, escape each line's dot in the `commentBody` and put a blank line between the lines (`2\. Opal 1 - <url>`, blank line, `4\. Opal 3 - <url>`); Jira then shows the numbers as written. A run with no gap — the full series, a batch of one, `3.` then `4.` — posts as a plain list.

Don't post links for PRs that weren't cut in this pass. Before posting, re-read the ticket's comments (`listJiraIssueComments`, every page) and drop any URL that already appears in one; if that leaves nothing, skip the comment.

### Milestone comments

Three comments mark the integration's progress:

| #   | When                                                                                                             | Says                                                                                                                                                                                          |
| --- | ---------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | Stage 1 — right after the Notion draft exists (the label edit is attempted first; its outcome doesn't gate this) | Initiated by [Technician] on the start date; page URL; the page's current statuses; the 10-business-day due date                                                                              |
| 2   | Stage 3 — once the **last Opal part** has merged **and applied**                                                 | The Okta and Opal PRs merged and applied (a UI-first cleanup PR may still be open); app live in Okta and requestable in Opal with its requestable groups; docs finalization next; day N of 10 |
| 3   | Stage 4 — only after the technician has **confirmed** the finalized page                                         | Integration complete; page URL; business days taken vs the target                                                                                                                             |

Rules for the milestone comments:

- **Never double-post.** Before each comment, check the ticket's existing comments (Stage 0 read them; re-read with `listJiraIssueComments` if that read is stale) for an earlier comment whose body **contains both** the runner marker "via the IT SSO Runner" **and** that comment's own phrase — "initiated by" (comment 1), "merged and applied (via the IT SSO Runner)" (comment 2 — also matches the 1.0.4-era "have both merged and applied (via the IT SSO Runner)"), "Integration complete" (comment 3). Every template carries the runner marker, so a human writing "integration complete" on the ticket doesn't suppress comment 3. If a match is there, this is a re-run: skip the comment and say so.
- **Fill every bracketed field from facts you hold** — the app name from the form, the technician resolved in Stage 0, the page URL kept from Stage 1, the requestable groups from the Opal groups part's access table. Never post a comment with a `[…]` bracket left in it.

Rules for both kinds:

- **Plain comments only.** A comment notifies the ticket's watchers on its own; don't add @mentions unless the technician asks.
- **A failed post is reported, not fatal.** Say that the comment couldn't be posted and why, then continue — the first catalog write in Stage 1 (create or update) is the only step whose failure ends the run.

---

## Moderator checklist — the gates, in order

- [ ] Intake read: form fields mapped, SSO doc fetched and extracted, provisional build path formed, form-vs-doc roles discrepancy surfaced if any
- [ ] Session renamed to `<App> - IT-SSO runner` (desktop: `set_session_title`; CLI: `/rename` suggested to the tech) — skipped silently where no rename tool exists
- [ ] Clock: start date written into comment 1 (or read back from it on a resumed session); every stage report and the first message of a resumed session end with "Day N of 10 business days — due …"; comment 2 carries day N, comment 3 the days taken
- [ ] Risk tier classified (Low / Medium / High → `device_trust_<tier>_risk`) from the form's sensitive-information answer + what the SSO doc shows the app is, with the evidence written down for the Okta PR
- [ ] Both repo clone paths confirmed with the technician (defaults assume `~/it-eng-iam-okta/it-eng-iam-okta-terraform` and `~/platform-configs`)
- [ ] `IAM Engineer` resolved from the task `assignee` — or the task is unassigned and you **asked** for the engineer's email
- [ ] **Stage 1:** catalog searched by `Software`, then the page created (statuses `In Progress`) or the existing one updated (no status downgrade) — that first **write** is the access check and a permission failure on it **ends the run**; ticket labelled `sso-runner` with the existing labels kept; milestone comment 1 posted (technician + page URL)
- [ ] **Stage 2:** build path **confirmed with the technician** before any code; on build-in-Terraform the SSO parameters were **asked for** (or the tech chose draft-first → `INSERT_` placeholders, real values requested right after the draft opened, none left when the PR is marked ready or merged); on UI-first the Rockstar JSON was in hand first
- [ ] Series planned (Okta PR + Opal Parts A, B and, when at least one auto-grant or role-mapping statement ends as a rule, C; UI-first cleanup reserved as the last number) and **every PR drafted in the same pass**, titled `[n/N] [App]: …` with the _Merge order_ block filled with real links in every body
- [ ] Every batch of PRs cut for the ticket (the Stage 2 series, the UI-first cleanup, any later fix-forward or re-cut PR) got exactly **one** PR-link comment — `PRs related to [App] integration:` then `n. <label> - <url>` lines (`Okta`, `Opal 1`…, `Okta cleanup`), series numbers kept, URLs already on the ticket dropped
- [ ] **Stage 3:** each PR merged strictly in number order, only after the one before it had merged **and applied**; re-planned where the draft plan predated that apply; required checks green; plan matched its expectations; merged on the tech's explicit go; apply confirmed
- [ ] UI-first only: cleanup PR cut as `[N/N]` **after** the import applied, linked into every body's _Merge order_ block, its own PR-link comment posted; merged last
- [ ] Milestone comment 2 posted once the last Opal part had merged and applied
- [ ] **Stage 4:** Okta PR and every Opal part applied; `okta-app-notion-docs` finalize pass run against the _same_ page; **technician confirmed the finalized page**; milestone comment 3 posted only after that confirmation
- [ ] No comment double-posted on a re-run (existing comments checked first) and none posted with a `[…]` bracket left in it
- [ ] No PR was marked ready for review unless the technician explicitly asked
