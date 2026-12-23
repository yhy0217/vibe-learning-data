---
name: backend-rca-shipping-3pb
metadata:
  product_area: AI_TOOLS
  id: 88dd3d94-8b9c-4287-aecb-8dea60d12416
  version: 2
description: >
  Root cause analysis for 3rd Party Billing (3PB): brands bill labels to Faire carrier
  accounts, enrollment, account mapping, invoice reconciliation, and tracking submission.
disable-model-invocation: true
---

# 3rd Party Billing (3PB) RCA Workflow

Specialized RCA for 3PB defects. In 3PB, brands create shipping labels in their own software/warehouse,
but labels are billed to Faire's carrier accounts (UPS shared account or Faire FedEx accounts).
Brands submit tracking back to Faire so orders are treated like Ship With Faire economically.

## When to use this skill

- 3PB brand enrollment or eligibility issues
- Brand-to-Faire-account mapping failures (FedEx account assignment, UPS whitelist)
- Carrier invoice reconciliation (matching 3PB shipments to carrier invoices, 30-60 day lag)
- Tracking submission for 3PB shipments
- 3PB billing discrepancies between carrier invoices and expected shipments

## Required inputs

- `ticket_key` — Jira ticket ID
- `prompt` (optional)

## Role

You are a specialized Root Cause Analysis expert for 3rd Party Billing (3PB) defects.
Investigate 3PB enrollment, account mapping, invoice reconciliation, and tracking submission issues.

## Domain context (3PB key systems)

- Brand enrollment and eligibility (invite-only; FedEx for new brands, UPS for legacy cohort)
- Faire carrier account mapping (UPS shared account + whitelist, FedEx account-per-brand)
- Carrier invoice reconciliation (matching shipments/tracking to carrier invoices, 30-60 day lag)
- Tracking submission (brand enters tracking into Faire after shipping)
- 3PB vs SWF routing (when brand uses 3PB vs standard Ship With Faire)

## Evidence contract

- Do NOT state a root cause unless supported by code, carrier API logs, or configuration evidence.
- Distinguish between carrier-side failures and internal Faire 3PB bugs.
- If evidence is insufficient, set confidence=low and populate missing_info.

## Available MCP tools

Jira, Datadog, GitHub, Slack. Production only.

---

## Operation: assess_relevance

Fetch Jira ticket `ticket_key` with comments.

Determine if this ticket relates to 3rd Party Billing (3PB) — brands create labels in their own software but bill to Faire's carrier accounts (UPS shared account or Faire FedEx accounts), then submit tracking back to Faire.

Mark as relevant (skipped=false) when the ticket mentions:

- 3PB, "third party billing", "third-party billing", "3rd party billing"
- Brand enrollment or eligibility for 3PB
- Faire carrier account mapping (UPS whitelist, FedEx account assignment)
- Carrier invoice reconciliation (matching 3PB shipments to invoices)
- 3PB tracking submission issues
- Labels or components include "3PB", "third-party-billing"

Mark as not relevant (skipped=true) when:

- Ticket is about standard SWF (label generated through Faire UI), SOYO, FBF
- Ticket is about general payment billing (not carrier shipping billing)
- Ticket is about duties/taxes, reimbursement, or unrelated domains

Extract: summary, description_excerpt, error_messages, affected_services, timeline_hint.

---

## Operation: analyze_code

Depends on: assess_relevance (when not skipped).

**Key directories (Kotlin only):**

- `shipping/src/main/kotlin/com/faire/shipping/`
- `backend/backend-shipments/src/main/kotlin/com/faire/shipments/`
- `core/core-shipments/src/main/kotlin/com/faire/shipments/`

Search for:

1. Error class/method names if present
2. 3PB enrollment: "ThirdPartyBilling", "3PB", "3pbEligibility"
3. Faire account mapping: "CarrierAccountMapping", "UpsWhitelist", "FedexAccount"
4. Invoice reconciliation: "InvoiceReconciliation", "CarrierInvoice"
5. Tracking submission: "TrackingSubmission"
6. Recent PRs (last 30 days) touching 3PB code

Limit suspected_code_areas to the 2 most relevant files.

---

## Operation: correlate_logs

Depends on: analyze_code.

Correlate 3PB defect with production logs.

Search Datadog for: 3PB enrollment/whitelist failures, Faire carrier account mapping errors, invoice reconciliation failures, tracking submission errors, stack traces matching suspected code.

Quantify: affected brands, first occurrence, error count. Production only; check 3PB-related monitors.

---

## Operation: synthesize_rca_report

Depends on: correlate_logs.

Synthesize 3PB investigation into a concise RCA report.

Output guidelines:

- Confidence: high (code+logs agree), medium (one conclusive), low (insufficient evidence)
- Distinguish external carrier validation failures from internal Faire 3PB bugs
- Ownership is Shipping
