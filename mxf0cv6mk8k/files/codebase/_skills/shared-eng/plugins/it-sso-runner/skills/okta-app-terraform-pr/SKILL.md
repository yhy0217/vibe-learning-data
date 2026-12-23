---
name: okta-app-terraform-pr
description: This skill should be used when the user wants to "cut the Okta PR", "add a SAML app to the Okta Terraform", "add an OAuth/OIDC app to Okta", "create the app stack for an app", "create Okta groups for an app", "import an existing Okta app into Terraform", "adopt the UI-created app", or "codify the Okta app" — i.e. open the it-eng-iam-okta-terraform PR that puts an app and its groups under Terraform, either built from scratch or imported after a UI-first setup. It is the Okta-repo worker in the flow moderated by `okta-app-integration`; pairs with `okta-app-opal-pr` (Opal) and `okta-app-notion-docs` (docs).
metadata:
  id: 7cef5c26-5960-47bd-bb80-e4c541ea548a
  product_area: IT_IAM
  version: 4
---

# Cutting the Okta Terraform PR

Opens the `it-eng-iam-okta-terraform` PR that puts an app and its groups under Terraform as a discrete app stack. Two paths end in the same place:

- **Build in Terraform** — the vendor's SSO doc gives concrete Okta SAML/OIDC steps; you ask the technician for the tenant-specific SSO parameters (the doc prefills what it states), then write the stack.
- **UI-first, then import** — the doc has no explicit Okta steps or uses a middleware like WorkOS; the tech builds the app in the Okta Admin UI and you adopt it via `import` blocks. Procedure: `references/ui-first-import.md`.

## Before you start

This skill expects three things from `okta-app-integration`. If you were invoked without them, say so and go get them rather than guessing:

1. **The intake facts** — app name, roles answer, SCIM/provisioning answer, the SSO-doc extraction (protocol, literal Okta values, group/role mapping), on Path A only the SSO parameters the technician gave or their draft-first choice (see _SSO parameters — ask first, placeholders only on request_; on Path B the Rockstar JSON carries the values and nothing is expected here), and the **risk tier** (Low / Medium / High) classified per the Okta Application Risk Matrix — see the moderator's Stage 0. The tier picks the sign-on policy; don't default it.
2. **The Notion draft page exists** (Stage 1 of the moderator). It's the access gate; no draft page means the gate was skipped.
3. **The build path was confirmed with the technician**, out loud, before any code. Never pick a path on your own read of the doc.

**Repo:** `Faire/it-eng-iam-okta-terraform`, default branch `main` — default local clone `~/it-eng-iam-okta/it-eng-iam-okta-terraform`; use the technician's actual clone path as confirmed by the moderator. **Read `CLAUDE.md` and `REARCHITECT.md` before touching any file.** The repo is mid-rearchitecture toward a discrete app-stack model: new apps go in `apps/<app-name>/`, never the monolith `saml_apps.tf` / `oauth_apps.tf`, and app-specific groups never go in the root `groups.tf`.

## Drafts, and values you can't know

Two rules inherited from the moderator, restated because this skill is where they bite:

- **Open every PR as a draft** (`gh pr create --draft`). The technician reviews and marks it ready — never do that for them unless they explicitly ask.
- **Never guess an SSO parameter — ask for it.** On Path A the tenant-specific values (ACS URL, audience / entity ID, redirect URIs, sign-out URL, tenant subdomain, …) live in the vendor's admin console; the SSO doc states some of them at best. Collect them from the technician **before writing the stack** — the list by protocol and the placeholder convention are under _SSO parameters — ask first, placeholders only on request_. If the technician would rather see the PR first, write explicit `INSERT_…` placeholders, open the draft, then **ask for the real values straight away** and push them. Anything else you had to template (a pattern copied from a similar app, a logo path) still goes in the `> [!IMPORTANT] Values to verify` callout with source and how to confirm.

---

## Path A — Build in Terraform

### SSO parameters — ask first, placeholders only on request

This applies to Path A only. On Path B the values come from the Rockstar JSON, and an obvious WorkOS / middleware integration is Path B by definition.

**If the moderator already passed the technician's answers (or their draft-first choice), use them as given and skip to _App definition_ — don't ask again.** Invoked standalone, or without them: **ask the technician, in one message, for every parameter the protocol needs.** Prefill anything the SSO doc states literally and ask them to confirm it; mark the rest as needed:

| Protocol                       | Parameters to ask for                                                                                                                                                                                                                                                                                                                                                                          |
| ------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| SAML (custom)                  | Single sign-on / ACS URL — this is also the Recipient URL and the Destination URL unless the technician explicitly says they differ, so **don't ask for those two**; Audience URI (SP Entity ID); Default RelayState (optional); Name ID format and application username; attribute statements the vendor expects, including any group attribute; sign-out / SLO URL if the vendor supports it |
| SAML (OIN `preconfigured_app`) | The app-specific settings the OIN template asks for (tenant subdomain, org ID, region, …)                                                                                                                                                                                                                                                                                                      |
| OIDC                           | Sign-in redirect URIs; post-logout redirect URIs; initiate-login URI; grant and response types; token endpoint auth method; what the vendor needs back (client ID, client secret, issuer / discovery URL) and where the technician will enter it                                                                                                                                               |

Then — unless the moderator already passed the technician's choice — offer it plainly: _"I can wait for these, or draft the PR now with placeholders and you fill them in afterwards — which do you prefer?"_

**If they choose draft-first, use explicit placeholders — never plausible fakes.** Every unknown value is an all-caps `INSERT_` token that is syntactically valid where it sits, so the stack still validates and the draft still plans:

- URLs: `https://INSERT_SSO_ACS_URL`, `https://INSERT_SSO_REDIRECT_URL`, `https://INSERT_POST_LOGOUT_REDIRECT_URL`, `https://INSERT_SSO_INITIATE_LOGIN_URL`, `https://INSERT_SSO_SIGNOUT_URL` — one token per URL field the parameter table asks for
- One distinct placeholder per field that holds its own value. The deliberate exception is SAML's `recipient` and `destination`: they **are** the ACS URL unless the technician explicitly says otherwise, so the template feeds all three from one `local.acs_url` and one placeholder, and you never ask for them separately; give one its own value only when the technician calls out a difference — a single find-and-replace must never fill two fields at once
- Bare strings: `INSERT_AUDIENCE_URI`, `INSERT_RELAY_STATE`, `INSERT_TENANT_SUBDOMAIN`; inside a JSON string, values only and one token per key (`{"<setting_key>": "INSERT_<SETTING_KEY>_VALUE"}`, e.g. `INSERT_SUBDOMAIN_VALUE` — the keys come from the OIN template and are never placeholders)
- Never placeholder a value the Spacelift plan resolves against Okta — the OIN `preconfigured_app` slug above all — because the draft must still plan; such values are looked up, not asked for
- Lists: one placeholder entry per expected value
- Enumerated fields (grant / response types, token endpoint auth method, Name ID format) take no placeholder — keep the template's default and list it under _Values to verify_ instead
- Angle-bracket tokens in the templates (`<app_key>`, `<App Display Name>`, `<app>`, `<App>`, `<tier>`, `<oin_slug>`, `<setting_key>`) are **not** placeholders for the technician — they are derived from facts you already hold or can look up (the app name, the Stage 0 risk tier, the OIN template's slug and setting keys) and filled the moment you write the stack. None may survive into the PR: `grep -rnE '<[A-Za-z][A-Za-z _-]*>' apps/<app-name>/*.tf` must be empty before the draft opens (the pattern matches `<app_key>`-style tokens only, not heredocs or `< 6.0` version constraints)
- `INSERT_` appears **only in live values, never in a comment** — the templates put it on value lines only, so the merge gate below is a plain `grep` with no false positives. Delete template lines you don't use rather than commenting them out, and never write a placeholder into a comment when you fill the stack

Nothing that looks real (no `https://acme.example.com/saml/acs`) — a reviewer must be able to tell a placeholder from a value at a glance, and `grep -rn INSERT_ apps/<app-name>/` must find every one of them. List them in the PR body under a `> [!IMPORTANT] Placeholders to replace` table: placeholder → field → where the technician finds the real value (usually the vendor's admin console → SSO settings). This is separate from _Values to verify_, which is for values you did fill in but had to infer.

**Right after the draft opens, ask for the real values.** List each placeholder and ask for its value; as answers arrive, replace them, run `terraform validate`, push, and move the row out of _Placeholders to replace_. Keep asking on every turn until none remain. **A placeholder never reaches Okta:** never treat the PR as ready and never merge it while `grep -rn INSERT_ apps/<app-name>/` returns anything — if the technician marked it ready or asks to merge with one left, ask for the value instead.

### App definition

New apps use the **discrete app stack** pattern: a folder under `apps/<app-name>/` with `providers.tf`, `variables.tf` (`env`, `state_bucket`), `data.tf` (`terraform_remote_state.core`), `main.tf`, and `resources/assets/<app>.png` (200×200). Copy the closest existing stack as the starting point. If the intake provided no logo, **ask the technician for one** (a file or a hosted URL) before opening the PR — don't omit `logo` or point it at a file that doesn't exist.

**SAML app** (`apps/<app-name>/main.tf`):

```hcl
locals {
  app_signon_policy_ids = data.terraform_remote_state.core.outputs.app_sign_on_policy_ids
  acs_url               = "https://INSERT_SSO_ACS_URL" # the technician's SSO / ACS URL — one value feeds sso_url, recipient and destination
}

module "<app_key>" {
  source = "../../modules/faire_okta_saml_app"

  env   = var.env
  label = "<App Display Name>"
  logo  = "<app>_logo.png"                   # place file in resources/assets/

  # Sign-on policy = the risk tier classified at intake (Okta Application Risk
  # Matrix): device_trust_low_risk | device_trust_medium_risk | device_trust_high_risk.
  # allow_access_before_start_date, faire_mobile and *_cloudflare_ztna are special
  # cases the technician picks explicitly — never derived.
  authentication_policy = local.app_signon_policy_ids["device_trust_<tier>_risk"]

  # Custom SAML settings — values come from the technician (see "SSO parameters");
  # the placeholders stay only on a draft-first PR, until the technician answers.
  # For an OIN app, REPLACE these four lines with the OIN pair shown after this block.
  sso_url     = local.acs_url         # ACS URL
  recipient   = local.acs_url         # = the ACS URL unless the technician explicitly says otherwise
  destination = local.acs_url         # = the ACS URL unless the technician explicitly says otherwise
  audience    = "INSERT_AUDIENCE_URI" # SP Entity ID

  groups = {
    "app-<app>-users" = {
      name        = "App-<App>-Users"
      description = ""
      priority    = 1
    }
    # one entry per role — see "Determine the groups"
  }
}
```

**OIN (preconfigured) SAML app** — same skeleton, but the four custom-SAML lines are **replaced** by the OIN pair; a stack never carries both. The slug and the setting **keys** come from the OIN template itself (look them up in the OIN catalog or the SSO doc — they are never placeholders, because the Spacelift plan resolves the slug against Okta and a fake one fails the draft's required checks). Only the setting **values** are the technician's, and only those may carry a placeholder on a draft-first PR:

```hcl
  preconfigured_app = "<oin_slug>"                                   # the real OIN catalog slug — looked up, never a placeholder
  app_settings_json = "{\"<setting_key>\": \"INSERT_<SETTING_KEY>_VALUE\"}"  # keys from the OIN template; one placeholder per key; values from the technician
```

**OAuth / OIDC app** (`apps/<app-name>/main.tf`):

```hcl
module "<app_key>" {
  source = "../../modules/faire_okta_oauth_app"

  env               = var.env
  label             = "<App Display Name>"
  grant_types       = ["authorization_code"]
  response_types    = ["code"]
  type              = "web"
  redirect_uris     = ["https://INSERT_SSO_REDIRECT_URL"]   # the technician's value replaces this; it stays only on a draft-first PR
  issuer_mode       = "DYNAMIC"
  # post_logout_redirect_uris, login_uri, consent_method, token_endpoint_auth_method from the technician
  # (see "SSO parameters" above; placeholders only on draft-first; enumerated fields keep defaults)
  # groups_claim_filter_name / _type / _value if the app maps roles from a groups claim
  authentication_policy = local.app_signon_policy_ids["device_trust_<tier>_risk"] # from the Stage 0 risk tier
}
```

Every literal value should trace back to the technician's answer, the SSO doc, or an existing stack. Draft-first placeholders go under _Placeholders to replace_; anything else you had to template goes in _Values to verify_.

### Determine the groups — take a first shot, then have the tech confirm

Groups live in the module's `groups` map in `apps/<app-name>/main.tf`. Propose the full set up front from the intake form and the SSO doc, and put the proposal in the PR body as a table for the technician to confirm.

**How many, and what they're called:**

| Situation                                                                                                             | Groups                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| --------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| No roles (intake says "different roles? → No" and the SSO doc describes none)                                         | One SSO access group: `App-<App>-Users`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| Roles, assigned via Okta group → app-role mapping                                                                     | `App-<App>-Users` for access **plus** one `App-<App>-<Role>` per role (PascalCase role: `App-<App>-Admin`, `App-<App>-Viewer`, …)                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| Roles provisioned over **SCIM push groups**                                                                           | In the `groups` map (assigned to the app, so SSO): either a matching `App-<App>-<Role>` per role and no Users group (Opal topology 2 — request `App-<App>-<Role>`, its `Push-*` twin nested; Vanta / Anyscale / Maestro) or a single `App-<App>-Users` access group (Opal topology 3 — request the `Push-*` role, Users nested; Namespace Labs). The `Push-<App>-<Role>` groups themselves (the established `Push-*` exception for SCIM-pushed groups) are **top-level `okta_group` resources, not map entries** — they carry provisioning, not SSO. Say which shape you propose in the PR's groups table |
| The vendor **mandates literal group names** for its claim/role mapping (e.g. RevealHold's `IPRO Legal Hold - <Role>`) | Use the vendor's exact names, spaces included — the README's "No Spaces (unless required)" carve-out. Say so in a comment.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |

Rules that apply unless the vendor mandates a literal name (last row above): prefix `App-` (or `Push-` for SCIM push groups), PascalCase, hyphens not underscores; keep the map alphabetized by hand. Every entry in the `groups` map is assigned to the app, so a group that must _not_ grant app access (a pure push group) belongs as a top-level `okta_group` resource instead.

**Deriving identifiers from the app name** (the form's name can contain spaces and punctuation — `(Not Real App) 6` is the worked case):

- **Group infix** — strip punctuation, PascalCase the words, keep digits: `NotRealApp6` → `App-NotRealApp6-Users`, `App-NotRealApp6-GlobalHoldManager`.
- **Stack directory and module name** — snake_case: `apps/not_real_app_6/`, `module "not_real_app_6"`.
- **Map keys** — lowercase, and hyphenate at the word boundaries of the PascalCase role so they stay legible: `App-NotRealApp6-GlobalHoldManager` → `"app-notrealapp6-global-hold-manager"` (matches `apps/revealhold`'s `ipro-global-hold-manager`), not `globalholdmanager`.
- **Okta `label`** stays the form's name verbatim — `"(Not Real App) 6"`.

**Groups claim with conventional names:** a `STARTS_WITH "App-<App>-"` filter also emits `App-<App>-Users`, which carries no role. That's fine — the app ignores it — but say so in a `main.tf` comment so a reviewer doesn't read it as a mistake.

**Where the roles come from:** the intake form's "different roles or permissions?" answer and the SSO doc's role/group-mapping section. When they disagree — form says no roles, doc lists seven — the moderator should already have surfaced it; propose the doc's set as the default, clearly labeled as needing confirmation.

**Auto-grant criteria are not Okta group rules.** When the form says certain attributes (pillar, team, department) should automatically grant access, don't add `okta_group_rule`s here — those become **Opal access rules** in the series' access-rules PR (`okta-app-opal-pr` Part C), which add members to the Opal-managed group.

```hcl
groups = {
  "app-<app>-users" = {
    name        = "App-<App>-Users"
    description = ""
    priority    = 1
  }
  "app-<app>-admin" = {              # one per role, if any
    name        = "App-<App>-Admin"
    description = ""
    priority    = 2
  }
}
```

### The PR (draft)

This PR is **`[1/N]` of the integration's series** — the moderator drafts the Opal parts in the same pass and gives you N. Branch `<github-handle>/okta-<app>` from `origin/main`; title `[1/N] [App]: Okta app stack` (e.g. `[1/4] Ververica Datastaging: Okta app stack`). Body:

- The **Merge order** block first — every PR in the series, linked, this one in bold (format in `okta-app-integration`, _The PR series_). The moderator fills in the links once every PR in the batch is open.
- The **proposed groups table** (Okta name → key → role) for the tech to confirm.
- **Where each SSO value came from** — the technician, the SSO doc, or a pattern from a similar stack — with inferred values in a `> [!IMPORTANT] Values to verify` callout (source, how to confirm) and, on a draft-first PR, a separate `> [!IMPORTANT] Placeholders to replace` table (placeholder → field → where the technician finds the real value).
- The **authentication policy**: the risk tier (Low / Medium / High) from the Okta Application Risk Matrix, the criteria it matched, and the evidence — the form's sensitive-information answer and what the SSO doc shows the app is. If the evidence was thin (blank form answer), list the tier under _Values to verify_.
- **Plan expectations** — creates only, in both envs unless something is prod-only.
- Apply the `claude` label (see the create-pr skill) and the session's standard attribution lines. **Open as a draft.**

Hand the PR URL to the moderator, which fills the _Merge order_ links and posts the batch's PR-link comment. If you were invoked directly (no moderator running), fill the real links into every _Merge order_ block in the series yourself and, if the ITIAM key is known, post that comment yourself, following `okta-app-integration`'s _PR-link comments_; if the key isn't known, ask for it.

Validate before pushing: `terraform init -backend=false && terraform validate` inside the app dir, then `rm -rf .terraform .terraform.lock.hcl`. The repo's `plan.yml` workflow plans on the PR.

**Draft-first PRs: once the whole batch is open (the moderator drafts the Opal parts in the same pass), the next message asks for the real values.** List every `INSERT_` placeholder with the field it stands for and ask the technician for each; replace, validate, push, and update the PR body as the answers come in, and keep asking until none remain.

---

## Path B — UI-first, then import

Follow **`references/ui-first-import.md`** end to end. In short: the tech completes the integration in the Okta Admin UI, exports the app (`GET /api/v1/apps/${appId}`) and each GUI-created group (`GET /api/v1/groups/${groupId}`) as JSON via the **Rockstar** extension's API Explorer, and pastes it in chat. You build the stack from that JSON, mirror every live field so the import plans as a no-op, add prod-gated `import` blocks, and open the **import PR** as `[1/N] [App]: Okta import` (draft) — in the same pass as the Opal parts. Once it has merged **and applied**, open the **cleanup PR** that deletes `imports.tf` as the series' last number, `[N/N] [App]: Okta remove import blocks` (draft). Hand the app JSON to `okta-app-notion-docs` (draft-pass update) so it can set the Notion draft's `Login Method` / `Provisioning Method`; the Notion write is that skill's, not this one's.

---

## Getting it merged — then the gate

The draft is not the finish line. Once the technician has reviewed it and marked it ready, **help them get it merged and applied**:

- Watch **only the required checks** — `gh pr checks <n> --required`: `lint`, `plan-monolith-preview` / `plan-monolith-prod`, `dismiss_stale_approvals`, `block_committer_approval`, and FSR (the Faire PR bot's `Fairely specific requirements` check — it needs one human approval and is not something you can re-run; failing with no approval yet means "waiting for a reviewer", not a defect). The optional `plan-apps-* (<app>)` matrix fans out across every stack and is informational; read only this app's job and compare it to the _Plan expectations_ in the PR body (Path A: creates only; Path B: imports plus the deliberate changes you called out). If a required monolith plan fails with `API call exceeded rate limit`, Okta throttled it — re-run the failed job (`gh run rerun <run-id> --failed`), don't change code. Surface anything genuinely unexpected to the tech **before** merge.
- Address review comments, re-push, and say what changed.
- **No placeholder survives to merge.** Re-run `grep -rn INSERT_ apps/<app-name>/` right before merging — not only when the PR was marked ready — and it must return nothing; if the technician marked it ready or asks to merge while one remains, don't merge: ask for that value instead.
- **Merge only on the technician's explicit go** — this changes live Okta. Never enable auto-merge.
- **Confirm the apply completed** — the `Terraform Apply` workflow (`apply.yml`, GitHub Actions on `main`) run for the merge commit. Merged ≠ applied, and everything downstream keys off applied.

Then the gate, which is about **merge order** and is the same on both paths: this PR is `[1/N]`, and nothing after it in the series merges until it has merged **and applied** — every Opal part resolves the app and groups by name from the live Okta org, so their plans fail until then. The Opal parts are already drafted (the moderator opened them alongside this one); after this apply the moderator (Stage 3) has them re-planned and merged in number order, following `okta-app-opal-pr`'s _Merging the series_. On Path B the **cleanup PR** is cut only after the import PR has applied, takes the last number, and merges last. Every merge in the series happens only on the technician's explicit go; the gate is necessary, not sufficient.

## Checklist

- [ ] Intake facts, Notion draft page, and a **confirmed** build path in hand before any code
- [ ] Read `CLAUDE.md` and `REARCHITECT.md`
- [ ] Discrete `apps/<app-name>/` stack — nothing added to `saml_apps.tf`, `oauth_apps.tf`, or root `groups.tf`
- [ ] Proposed group set (count + names) in the PR body as a table, derived from the intake form + SSO doc
- [ ] No `okta_group_rule` for the form's auto-grant criteria — those are Opal access rules (`okta-app-opal-pr` Part C)
- [ ] Group names: correct prefix (`App-` / `Push-`), PascalCase, map alphabetized; vendor-mandated names verbatim where required
- [ ] Authentication policy = the Stage 0 risk tier (Low / Medium / High → `device_trust_<tier>_risk`), with the tier and its evidence stated in the PR body
- [ ] Logo in `resources/assets/`, 200×200, referenced by `logo` — if the intake provided none, **ask the technician for one**; don't silently omit it
- [ ] Path A: SSO parameters **asked for** before writing the stack; if the tech chose draft-first, `INSERT_` placeholders only (never plausible fakes), listed under _Placeholders to replace_, and the tech prompted for the real values right after the draft opened
- [ ] `grep -rn INSERT_ apps/<app-name>/` returns nothing before the PR is marked ready or merged
- [ ] SAML: the stack carries **either** the custom-SAML values **or** `preconfigured_app` + `app_settings_json`, never both
- [ ] No template angle-bracket token (`<app_key>`, `<App>`, `<tier>`, …) left in any `.tf` — `grep -rnE '<[A-Za-z][A-Za-z _-]*>' apps/<app-name>/*.tf` empty before the draft opens; those are filled from the app name and risk tier
- [ ] Every inferred or templated value in a `> [!IMPORTANT] Values to verify` callout with source and how to confirm
- [ ] `terraform validate` clean; `.terraform*` removed before commit
- [ ] **PR opened as a draft**, titled `[1/N] [App]: …`, body opening with the _Merge order_ block — not marked ready unless the tech asks
- [ ] After the tech marked it ready: checks green, this app's plan job matched the PR's plan expectations, review comments addressed, merged on the tech's **explicit go**, **apply confirmed** — before anything later in the series is merged
- [ ] UI-first only: app + group JSON received via Rockstar; import PR `[1/N]` (draft); cleanup PR removing `imports.tf` as `[N/N]` (draft) **after** the import PR applied, its link handed to the moderator for its own PR-link comment (invoked directly: links and comment done yourself, per `references/ui-first-import.md` Steps 6–7)

Related: `okta-app-integration` (moderator), `okta-app-opal-pr`, `okta-app-notion-docs`. Precedents anyone can open: `apps/revealhold` (OIDC import — it-eng-iam-okta-terraform#1094, cleanup #1158), `apps/numos` (SAML import, prod-only stack), Namespace Labs (it-eng-iam-okta-terraform#1220 import, #1221 cleanup).
