---
name: rca-hackerone-triage
description: >
  Guide the Security on-call engineer through triaging a HackerOne bug bounty submission end-to-end.
  Use this skill whenever someone provides a HackerOne JIRA ticket (e.g. FD-XXXXXX) and asks
  to triage it, assess severity, validate the finding in code, or draft communication templates
  for Slack or HackerOne. Also triggers on phrases like "triage this bug bounty", "assess this
  HackerOne finding", "what severity is this", "copy the acknowledgement template", or
  "reach out to the pod about this security issue".
metadata:
  product_area: SECURITY
  id: 3a7f2c1e-9b4d-4e8a-b5f6-d2c0e1a8f3b7
  version: 1
---

# HackerOne Triage Skill

This skill guides Security on-call engineers through the full HackerOne triage workflow — from
reading the JIRA ticket, through code validation and severity assessment, to drafting all
internal and external communication templates.

Reference docs:

- Severity framework: [Security Issue Severity Assessment](https://www.notion.so/faire/Security-Issue-Severity-Assessment-2692efb5c25a8012b768f4f28e2bef9d)
- HackerOne Operational Guide: [HackerOne Operational Guide](https://www.notion.so/faire/HackerOne-Operational-Guide-2082efb5c25a800da95ac2b21e5969f7)

---

## Step 1: Fetch the JIRA Ticket

Use `mcp__jira__fetch_jira_issue` with `includeComments: true` to load the full ticket (e.g. `FD-335992`).

Extract and note:

- **Reporter / hacker handle** (for template personalization)
- **Weakness class** (e.g. IDOR, XSS, SSRF)
- **Affected endpoint(s) or page(s)** (URL path, HTTP method, or UI surface)
- **Reproduction steps** — the exact request or interaction the hacker described
- **HackerOne triage status** — has H1 validated/reproduced it?
- **H1 severity assessment** — AC (attack complexity), VC (value of compromise), etc.

---

## Step 2: Validate the Finding in Code

Search the relevant codebase for the affected endpoint, page, component, or API call. You are looking to
**confirm or refute** the reported vulnerability with code evidence. Do not just trust the report.

### Finding the relevant code

#### Backend (Java/Kotlin)

Search for the route handler by path fragments:

```text
e.g. "boards/{board_token}/items" → grep for @Path, @GET/@POST/@PUT/@DELETE
```

**What to check:**

1. **Is the reported behaviour present?** Read the handler and any called services end-to-end.
2. **Are there missing authorization or filtering checks?** Look for:
   - Token ownership validation (is the caller's session checked against the resource?)
   - State/status filtering (e.g. `lifecycleState == PUBLISHED`)
   - Role or capability checks
3. **Does a fix already exist?** Check if the filter is present in some paths but not others
   (e.g. present on list/fetch but missing on create/update responses).
4. **Note the `@TagProductArea` annotation** on the handler class — you'll need this for pod assignment.

#### Frontend (TypeScript/React)

Frontend vulnerabilities typically manifest in one of these layers:

- **API call** — a `fetch`/`axios`/generated client call that sends a request to a backend endpoint
- **Page or component** — a React component that renders data without proper checks
- **Route guard** — missing authentication or role checks on a Next.js route

Search by the URL path fragment, component name, or data type mentioned in the report:

```bash
# Example: find where a board items API call is made
grep -r "boards.*items\|board_token" packages/ --include="*.ts" --include="*.tsx" -l
```

**What to check:**

1. **Is the reported behaviour present?** Read the component or API call end-to-end.
2. **Are there missing authorization or data-filtering checks on the client side?** Look for:
   - Rendering data that should be gated (e.g. draft/unpublished states displayed without a check)
   - Missing role or session guards on route access
   - Responses passed through to the UI without sanitization (relevant for XSS)
3. **Note which files are involved** — you'll need them to determine pod ownership in Step 4.

### Document your finding

State clearly:

- Whether the vulnerability is **confirmed**, **not confirmed**, or **partially confirmed**
- The file(s) and approximate line numbers of the relevant code
- A one-sentence plain-English explanation of why it's a problem

---

## Step 3: Assess Severity

Fetch the severity framework Notion doc and apply the four-question framework:

| #   | Question                                                                  | Signal                                                                           |
| --- | ------------------------------------------------------------------------- | -------------------------------------------------------------------------------- |
| Q1  | How critical is the product area? (core business vs. internal/low-impact) | Checkout/payments/auth = Critical; Boards/discovery = Medium                     |
| Q2  | What kind of data is at risk?                                             | PII/auth tokens/payments = High; draft business data = Medium; cosmetic/UI = Low |
| Q3  | Sniff test — is it plausibly exploitable?                                 | Reproducible in code or on staging = Passes                                      |
| Q4  | Mitigating factors?                                                       | Requires auth, requires guessing opaque tokens, read-only, small population      |

Then map to a priority:

| Priority | When to use                                                                                      |
| -------- | ------------------------------------------------------------------------------------------------ |
| **P0**   | Direct impact to core business (checkout, payments, auth) AND sensitive data or service-wide DoS |
| **P1**   | Significant risk to important features, sensitive data exposure, or reliable account compromise  |
| **P2**   | Exploitable but limited: authenticated misuse, localized impact, somewhat-protected data         |
| **P3**   | Minor issues, cosmetic, or requiring highly unlikely attacker conditions                         |

Start with your instinct, then adjust: reduce if mitigating factors are strong or data is low-sensitivity;
increase if core CUJ or cascading impact.

Present your severity recommendation with a clear rationale for each of the four questions.

---

## Step 4: Determine Pod Ownership

Follow the instructions for the relevant repo.

### Backend

From the `@TagProductArea` annotation found in Step 2, look up the owning pod:

```text
protos/protos-backend-logging/src/main/proto/faire/logging/product_area.proto
```

Find the enum entry matching the `ProductArea` value, read the `(pod)` field, then look that pod up in:

```text
protos/protos-backend-logging/src/main/proto/faire/logging/pod.proto
```

Note the pod's `(jiraNameOverride)` (human name).

### Frontend

The frontend uses file-based ownership via `.productarea.yml` files to determine code ownership.

#### Step 4a — Find the product area for the affected file(s)

Run `faire blame` on the most relevant file identified in Step 2:

```bash
faire blame <path/to/affected/file.tsx> --why
```

This prints the resolved `ProductArea` value and the `.productarea.yml` rule that matched it.
If the file is unattributed, walk up the directory tree to find the nearest `.productarea.yml`
and check its glob patterns.

#### Step 4b — Find the owning pod for that product area

Look up the `ProductArea` value in:

```text
packages/web-api/web-api/src/faire/logging/ProductArea.ts
```

Find the enum entry and read its `@protobufOption (pod) = FAIRE_POD_*` JSDoc annotation.
This gives you the pod name (e.g. `FAIRE_POD_EVALUATE`).

---

## Step 5: Offer Communication Templates

After completing the analysis, **always offer to copy each relevant template to the clipboard via
`pbcopy`**. Ask the user which one(s) they want to be copied.

Present a numbered menu like:

```text
Which template(s) would you like copied to your clipboard?
  1. HackerOne Acknowledgement (public, visible to hacker + H1 team)
  2. Internal Slack — finding reproduced (to owning pod channel)
  3. Internal Slack — finding NOT yet reproduced (early alignment)
  4. HackerOne Payout Message (after severity alignment is complete)
```

### Template 1 — HackerOne Acknowledgement

Post as a comment visible to all on the HackerOne submission. Send within **1 business day** of
H1 completing their triage.

```text
Hello @<hacker_handle>,

Thank you for your detailed submission and clear reproduction steps.

Faire has been able to validate the behaviour you described.
<1-2 sentence summary of the issue, its risk, and the vulnerability class>

At this stage, we are working to confirm the full impact and intended behaviour with our
internal engineering team. We'll follow up here with additional details once that review
is complete.

Really appreciate your help in identifying this, and thank you again for your responsible disclosure!

Best regards,
@<your_handle>
```

### Template 2 — Internal Slack (finding reproduced, JIRA ticket created)

Send to the owning pod's Slack channel. Add the Slack thread link as a comment on the
JIRA ticket `https://fairewholesale.atlassian.net/browse/<JIRA_KEY>` so future on-call
engineers can find the discussion.

```text
Hello <Pod>,

We've created security ticket https://fairewholesale.atlassian.net/browse/<JIRA_KEY> from a
HackerOne submission that has been verified by the HackerOne triage team.
A summary of the issue is: <one-sentence description of the vulnerability and affected endpoint/page/component>.

Based on the submission and triage it aligns with Faire's criticality level of <P0/P1/P2/P3>,
and we'd like to make sure there is alignment with your team on that levelling given you have
the most context to the code.
```

### Template 3 — Internal Slack (finding NOT yet reproduced, early alignment)

Use when H1 has not yet validated the finding but you want to start the internal conversation early.

```text
Hello <Pod> (cc @<engineering_manager>). Our HackerOne bug bounty program received a
<weakness class> finding relating to <affected feature(s)>.

While the finding has not yet been reproduced by the HackerOne triage team, we wanted to open
the lines of communication as to what priority level this finding might be before any JIRA
tickets are created.

Based on the details of the submission the Security team feels it would be Priority <P0/P1/P2/P3>,
and we'd like to make sure there is alignment with your team as the domain experts on that levelling.

<Brief description of the affected endpoint(s)/page(s)/component(s) and the reported behaviour>
```

### Template 4 — HackerOne Payout Message

Post as a comment visible to all once severity alignment is complete and payout is approved.
Tag Bryan Holder in #hackerone-alerts to trigger the payout.

```text
Thank you @<hacker_handle> for this submission.

We have assessed this as a <P0 Critical / P1 High / P2 Medium / P3 Low> finding and we are
actively working on remediation.

We appreciate the effort you put into the submission.

@<your_handle>
```

---

## SLA Reminders

| Action                           | Owner                          | SLA                                   |
| -------------------------------- | ------------------------------ | ------------------------------------- |
| Acknowledgement (post H1 triage) | Security on-call               | 1 business day                        |
| Internal triage + alignment      | Security on-call               | 2 business days after acknowledgement |
| Payout                           | Bryan Holder / Waylon Janowiak | 1 business day after alignment        |

---

## Output Format

After completing the analysis, present a triage summary in this structure:

```text
## Triage Summary: <JIRA_KEY>

**Vulnerability**: <one-line description>
**Legitimate?**: Yes / No / Partial — <evidence from code>
**Key code location**: <file>:<line>

**Severity: <P0/P1/P2/P3> (<Critical/High/Medium/Low>)**
- Q1 (Criticality): <assessment>
- Q2 (Data sensitivity): <assessment>
- Q3 (Sniff test): Passes / Fails — <reason>
- Q4 (Mitigating factors): <list>

**Owning Pod**: <pod name>
```

Then offer the template menu from Step 5.
