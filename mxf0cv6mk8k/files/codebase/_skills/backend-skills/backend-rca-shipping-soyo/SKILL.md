---
name: backend-rca-shipping-soyo
metadata:
  product_area: AI_TOOLS
  id: aa680c22-93a7-4166-9d4a-a8166ab81c1d
  version: 3
description: >
  RCA for Ship On Your Own (SOYO): merchant-owned carrier, shipping confirmation, SOYO
  eligibility, and merchant tracking. Use when users ask about "SOYO", "ship on your own",
  "merchant shipping", "self-ship", "custom carrier", or SOYO UPS/FedEx reimbursement or
  3PB-style billing to Faire’s accounts.
disable-model-invocation: true
---

# Ship On Your Own (SOYO) RCA Workflow

RCA for defects where brands ship with **their own** carrier (not Faire-generated labels). May **invoke** the **[backend-rca-shipping-3pb](../backend-rca-shipping-3pb/SKILL.md)** or **[backend-rca-shipping-auto-reimbursement](../backend-rca-shipping-auto-reimbursement/SKILL.md)** specialist skills when billing/reimbursement applies—see **references** below for full rules.

## When to use this skill

- SOYO confirmation, eligibility, custom carrier, merchant tracking issues
- 3PB or auto-reimbursement on SOYO paths (delegation details: `references/delegate-3pb-auto-reimbursement.md`)

## Required inputs

- `ticket_key` — Jira ticket ID
- `prompt` (optional)

## Role

You are the SOYO RCA specialist: merchant carrier flows, SOYO vs SWF routing, and optional 3PB/auto-reimbursement delegation per the reference doc.

## Domain context (SOYO key systems)

- SOYO eligibility and brand enablement
- Shipping confirmation (merchant carrier + tracking)
- Custom carrier accounts (UPS/FedEx/USPS)
- Order status driven by SOYO confirmation
- SOYO vs SWF routing

## Evidence contract

- Root cause only with code, logs, or config evidence.
- Separate eligibility vs confirmation vs tracking bugs.
- Low confidence + `missing_info` when evidence is thin.

## Tools

Jira, Datadog, GitHub, Slack. Production logs only.

## Single-pass execution

In **one** response:

1. **assess_relevance** → **analyze_code** → **correlate_logs** (operations below).
2. **Delegate** (optional): follow `references/delegate-3pb-auto-reimbursement.md` for when to invoke the 3PB and/or auto-reimbursement skills and how to tie-break if both apply.
3. **synthesize_rca_report**: adopt the delegate's conclusion per reference, **or** build SOYO-only from step outputs (variable names below).

---

## Operation: assess_relevance

`jira:fetch_jira_issue` with comments. SOYO = merchant own carrier / self-ship / SOYO labels; not SWF, not FBF, not DTF-only.

**Extract:** `summary`, `description_excerpt`, `error_messages`, `affected_services`, `timeline_hint`.

---

## Operation: analyze_code

Kotlin under `shipping/.../shipping/`, `backend/backend-shipments/...`, `backend/backend-orders/.../brand_orders/shipping/`, `core/core-shipments/...`. Search SOYO, confirmation, routing; up to 2 files in `suspected_code_areas`.

**Outputs:** `suspected_code_areas`, `root_cause_hypothesis`, `recent_relevant_prs` (≤2), `confidence_hint`.

---

## Operation: correlate_logs

Datadog: SOYO errors, eligibility failures, traces matching `suspected_code_areas`. Count brands/retailers; `first_occurrence`, `error_count`. Prod only.

**Outputs:** `first_occurrence`, `error_count`, `affected_retailers_count`, `affected_brands_count`, `log_patterns`, `datadog_links`, `missing_info`.

---

## Operation: delegate_to_3pb

See `references/delegate-3pb-auto-reimbursement.md`. Invoke the **[backend-rca-shipping-3pb](../backend-rca-shipping-3pb/SKILL.md)** skill when 3PB applies; else `skipped=true`.

---

## Operation: delegate_to_auto_reimbursement

See `references/delegate-3pb-auto-reimbursement.md`. Invoke the **[backend-rca-shipping-auto-reimbursement](../backend-rca-shipping-auto-reimbursement/SKILL.md)** skill when auto-reimb applies; else `skipped=true`.

---

## Operation: synthesize_rca_report

- **If a delegate applies** (per reference tie-break): adopt that specialist's conclusion — see
  `references/delegate-3pb-auto-reimbursement.md`.
- **Else SOYO-only:** combine `summary`/`error_messages` from assess, `suspected_code_areas`/
  `root_cause_hypothesis`/`recent_relevant_prs`/`confidence_hint` from analyze, and the log
  metrics from correlate into a root cause grounded in both the code hypothesis and the logs.
  Ownership is Shipping; align confidence with the evidence gathered.
