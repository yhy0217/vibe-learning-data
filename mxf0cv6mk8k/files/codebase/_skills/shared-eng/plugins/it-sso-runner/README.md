# IT SSO Runner (it-sso-runner)

IT IAM's runner for onboarding an application to Faire's Okta + Opal IAM stack — from the Jira intake form to a documented, requestable app. One command starts the process; three worker skills each cut one deliverable, and the moderator enforces the gates between them.

## What's New

### 1.0.6

- The Opal skills look for the `opal-config` and `opal-okta-groups` stacks under `infra/terraform/sox/it_engineering/`, where Faire/platform-configs#50736 moved them.

### 1.0.5

- The Opal side follows the new two-stack layout (`opal-config` and `opal-okta-groups`) as a series of parts: approvers and app tile, then groups, then access rules.
- Every PR for an integration, Okta and Opal, is drafted in one pass and titled `[n/N]` in merge order, with a merge-order block in each description.
- Whenever PRs are cut, one minimal Jira comment lists their links in merge order — "PRs related to [App] integration:" then `1. Okta - …`, `2. Opal 1 - …`, and so on.

### 1.0.4

- Release notes appear in the plugin description and in this section, one sentence per change.

### 1.0.3

- The SSO/ACS URL is taken as the recipient and destination URL too, so the technician gives one value unless they call out a difference.
- Each session is renamed to `[App] - IT-SSO runner` as soon as the intake form gives the app name.
- A light clock tracks the ten-business-day target from the first run and closes every stage report with "Day N of 10 — due …".

### 1.0.2

- The Jira ticket gets the `sso-runner` label and three milestone comments: initiated, both PRs applied, integration complete.
- On the build-in-Terraform path the SSO parameters are asked for before any code; if the technician wants the draft first, explicit `INSERT_…` placeholders are used and replaced before merge.
- The technician confirms the finalized catalog page before the closing comment is posted.

### 1.0.1

- The entry command is `/it-sso-runner:run`, all four skills load in the Plugins page, and the Opal access-rules guidance was tightened after review.

## What It Does

Given an IAM intake ticket (`ITIAM-####`, the _New SSO / App Integration_ form), the plugin:

1. **Reads the intake** — the form's app details, contacts, provisioning method, approvers, requesting audience, and the vendor's SSO documentation; classifies the app's **risk tier** (Low / Medium / High → the matching `_core` device-trust sign-on policy) per the Okta Application Risk Matrix.
2. **Drafts the Notion catalog page** in the Apps & Services Catalog _before any code_ — `SSO Status` / `Provisioning Status` = _In Progress_. This is the access gate: only people with edit access to the catalog can create the page, so a permission failure ends the run. Once the page exists, the Jira ticket gets the `sso-runner` label and a comment naming the technician and linking the draft page.
3. **Confirms the build path with the technician** — build the app in Terraform (asking the technician for the tenant-specific SSO parameters first), or (for middleware such as WorkOS) build it in the Okta Admin UI first and import it via the Rockstar extension's JSON export.
4. **Drafts every PR at once**, titled `[n/N]` in merge order — the Okta PR (`Faire/it-eng-iam-okta-terraform`, a discrete `apps/<app>/` stack with the proposed group set) and the Opal parts (`Faire/platform-configs`: approvers + app tile in `opal-config`, groups in `opal-okta-groups`, access rules back in `opal-config` when an auto-grant or role-mapping statement on the form ends as a rule). One minimal Jira comment lists the links.
5. **Merges the series in order** — each PR only after the one before it has merged and applied, because each later stack looks the earlier one up by name. Once the last Opal part has applied, a Jira comment tells the ticket's watchers.
6. **Finalizes the Notion page** — `SSO Status` → Complete, `Provisioning Status` → JIT/SCIM Complete, `Managed via Opal?`, final groups and Okta config — asks the technician to confirm it, then posts the closing "integration complete" comment on the ticket.

Every PR is a draft. Tenant-specific SSO parameters (ACS URL, audience / entity ID, redirect URIs) are asked for before any code is written — or, if the technician wants the draft first, written as explicit `INSERT_…` placeholders that are replaced before merge. Anything else the skills had to infer is listed under a _Values to verify_ callout — never presented as fact.

## Available Skills

### okta-app-integration — the moderator (entry point)

Reads the intake form and SSO doc, runs the gates, and hands each deliverable to the worker that owns it.

**Use when:** someone gives you an `ITIAM-####` intake URL, or asks to "integrate an Okta app" / "onboard an app to Okta and Opal".

See [skills/okta-app-integration/SKILL.md](skills/okta-app-integration/SKILL.md).

### okta-app-terraform-pr — the Okta PR

Builds the discrete app stack (SAML or OIDC), derives the group set and names, picks the sign-on policy from the risk tier, opens the draft PR as `[1/N]` of the series. Covers both the build-in-Terraform path and the UI-first import path ([references/ui-first-import.md](skills/okta-app-terraform-pr/references/ui-first-import.md)).

**Use when:** "cut the Okta PR", "add a SAML/OIDC app to the Okta Terraform", "import an existing Okta app into Terraform".

See [skills/okta-app-terraform-pr/SKILL.md](skills/okta-app-terraform-pr/SKILL.md).

### okta-app-opal-pr — the Opal PRs

Registers the app and its groups in Opal as a series of parts across the two Opal stacks (approvers + app tile, groups, access rules), drafted alongside the Okta PR: approvers from the intake form, audience-scoped visibility, `[TOOL] [Role]` friendly names, permanent access by default, nesting and catalog mappings when the group topology needs them, and Opal access rules for any auto-grant criteria or role mappings on the form.

**Use when:** "cut the Opal PRs", "make an app requestable in Opal".

See [skills/okta-app-opal-pr/SKILL.md](skills/okta-app-opal-pr/SKILL.md).

### okta-app-notion-docs — the catalog page

Two passes: **draft** at intake (the gate) and **finalize** after the Okta PR and every Opal part apply. Fills only the catalog fields IT actually uses; people fields come from the intake ticket (Service Owner ← business owner, Tool Admin ← technical contact, IAM Engineer ← the task assignee).

**Use when:** "draft the catalog page for an app", "document the integration in Notion".

See [skills/okta-app-notion-docs/SKILL.md](skills/okta-app-notion-docs/SKILL.md).

## Available Commands

| Command                         | What it does                                                                             |
| ------------------------------- | ---------------------------------------------------------------------------------------- |
| `/it-sso-runner:run <jira-url>` | Runs the whole flow from an intake ticket URL — the friendly entry point for technicians |

Renamed in 1.0.1 from `/it-sso-runner:integrate-app`; the old name has no alias, so update any saved prompts.

Skills are also directly invocable, e.g. `/it-sso-runner:okta-app-opal-pr`, and the moderator triggers on its own when an `ITIAM-####` URL is pasted with a request to integrate the app.

## Installation

Claude Code:

```text
/plugin marketplace add faire/shared-eng
/plugin install it-sso-runner@faire-shared-eng
/reload-plugins
```

Those are Claude Code session commands. From a plain shell the equivalents are:

```bash
claude plugin marketplace add faire/shared-eng
claude plugin install it-sso-runner@faire-shared-eng
```

In the Claude desktop app, the **Plugins** page lists it under _Faire/shared-eng_ — click **Install**, and **Update** when a new version lands on `main`.

Cursor:

```text
/add-plugin it-sso-runner
```

The plugin is **opt-in** (not auto-installed). Ask in `#it-iam-private` if you can't see it.

## Prerequisites

Everything runs **as you**, through your own connectors and credentials — the plugin grants nothing it doesn't already have:

- **Notion MCP** connected, with **edit access to the Apps & Services Catalog** (this is the hard access check — the draft page won't save without it)
- **Atlassian MCP** connected, with access to the `ITIAM` Jira project
- `gh` authenticated with write access to `Faire/it-eng-iam-okta-terraform` and `Faire/platform-configs`, and local clones of both (defaults `~/it-eng-iam-okta/it-eng-iam-okta-terraform` and `~/platform-configs`; the moderator confirms your actual paths)
- `terraform` (or `tofu`) on `PATH` for local `validate`; `platform-configs` uses its bundled `./trunk`
- For the UI-first path: the **Rockstar** Chrome extension for Okta Admin

## Guardrails

- Every PR opens as a **draft**; the technician marks it ready and authorizes the merge. The skills never enable auto-merge.
- **Merge order is fixed:** every PR is drafted at once, but they merge in their `[n/N]` order — Okta, then the Opal approvers + app tile, groups, and access rules — each only after the one before it has merged and applied.
- Opal durations are **permanent by default**; friendly names are `[TOOL] [Role]`; approvers and audience come from the intake form only.
- **SSO parameters are asked for, never guessed.** On the build-in-Terraform path the technician supplies the ACS URL, entity ID, redirect URIs and the like before any code is written. If they prefer to see the PR first, the stack uses explicit `INSERT_…` placeholders and the skill asks for the real values as soon as the draft opens. Nothing merges with a placeholder in it.
- Other inferred or templated values land in a _Values to verify_ callout, with how the technician confirms them.
- **A light clock.** The target is ten business days from the technician's first run on the ticket. Every stage report and the Jira milestone comments say which day it is and when it's due; past the target it says so plainly and nothing escalates on its own.
- An app is **never rolled out to all employees on the form's say-so** — the technician confirms it and gets buy-in from the rest of the IAM team before any all-employee access rule is touched.

## Owners

Faire IT Engineering — IAM. Questions: `#it-iam-private`.
