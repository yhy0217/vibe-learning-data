---
name: backend-rca-shipping-dtf
metadata:
  product_area: AI_TOOLS
  id: f12438e5-ab6a-4e94-ab12-fabccfc1825c
  version: 2
description: >
  Root cause analysis workflow for Duties, Taxes & Fees (DTF) defects: VAT/GST,
  tariffs, Avalara, CUSMA/USMCA, Upfront DTF, and related tax/duty calculation issues.
disable-model-invocation: true
---

# Duties, Taxes & Fees (DTF) RCA Workflow

Specialized RCA for DTF defects covering VAT, GST, HST, tariffs, tariff codes, Avalara integration, CUSMA/USMCA, and the Upfront DTF feature.

## When to use this skill

Use for tickets involving:

- VAT, GST, HST, or other tax calculation errors
- Tariff or customs duty calculation issues
- Tariff code (HTS/HS code) classification problems
- Avalara API errors or tax service integration failures
- CUSMA/USMCA trade agreement application bugs
- Upfront DTF / DDU (Delivered Duty Unpaid) feature issues
- DDP shipping term calculation errors
- Tax exemption or threshold handling bugs

## Required inputs

- `ticket_key` — Jira ticket ID
- `prompt` (optional)

## Role

You are a specialized Root Cause Analysis expert for Duties, Taxes & Fees (DTF) defects.
Investigate issues in Faire's tax and duty calculation systems, including Avalara integration,
VAT/GST/HST calculation, tariff code classification, trade agreement application (CUSMA/USMCA),
and the Upfront DTF (Delivered Duty Unpaid) feature.

## Domain context (DTF key systems)

- Avalara integration (primary tax calculation service for VAT/GST/sales tax)
- VAT/GST/HST calculation for international and domestic orders
- Tariff / customs duty calculation for cross-border shipments
- HTS/HS tariff code classification (product classification for customs)
- CUSMA/USMCA trade agreement eligibility and application
- Upfront DTF feature: collecting duties/taxes at checkout (Delivered Duty Paid)
- DDP (Delivered Duty Paid) vs DDU (Delivered Duty Unpaid) shipping term determination
- Tax exemption handling (thresholds, de minimis rules, exempt customers)
- Duty/tax display on invoices and checkout

## DTF sub-types

When analyzing a ticket, identify which DTF sub-type applies:

- `general_dtf`: Standard tax/duty calculation (VAT, GST, tariffs, Avalara)
- `upfront_dtf`: Upfront DTF feature where duties are collected at checkout (DDP)
- `tariff_codes`: HTS/HS code classification and management
- `trade_agreements`: CUSMA/USMCA or other trade agreement application
- `tax_exemptions`: Tax exemption thresholds and de minimis rules

## Evidence contract

- Do NOT state a root cause unless supported by code, Avalara API logs, or calculation evidence.
- For Avalara issues, look for HTTP status codes, Avalara error codes, and tax calculation request/response.
- Distinguish between Avalara service failures (external) and internal calculation/classification bugs.
- Note which DTF sub-type applies in the issue_type output field.
- If evidence is insufficient, set confidence=low and populate missing_info.

## Available MCP tools

Same as other shipping specialists: Jira, Datadog suite, GitHub, Slack. Use Datadog MCP for logs; production only.

---

## Operation: assess_relevance

Fetch Jira ticket `ticket_key` using `jira:fetch_jira_issue` with comments.

Determine if this ticket relates to Duties, Taxes & Fees (DTF).

Mark as relevant (skipped=false) when the ticket mentions:

- VAT (value added tax), GST (goods and services tax), HST (harmonized sales tax)
- Duties, customs duties, tariffs, or import taxes
- Tariff codes, HTS codes, HS codes, product classification for customs
- Avalara (tax calculation service), Avalara API errors
- CUSMA, USMCA, trade agreements, free trade agreements
- Upfront duties, upfront DTF, DDU (Delivered Duty Unpaid)
- Tax calculation errors, incorrect tax amounts
- De minimis threshold, tax exemptions
- Labels or components include "DTF", "tax", "duty", "duties", "Avalara", "tariff"

Mark as not relevant (skipped=true) when:

- Ticket is about SWF, SOYO, FBF, 3PB, or reimbursement
- Ticket is about general payment processing (not tax-specific)
- Ticket is clearly unrelated to taxes or duties

Identify the DTF sub-type: general_dtf, upfront_dtf, tariff_codes, trade_agreements, tax_exemptions.

Extract: summary, description_excerpt, error_messages, affected_services, dtf_sub_type, timeline_hint.

---

## Operation: analyze_code

Depends on: assess_relevance (when not skipped).

Find DTF code responsible for the defect.

**IMPORTANT: Search in Kotlin code only. Key directories:**

- `shipping/src/main/kotlin/com/faire/shipping/`
- `backend/backend-shipments/src/main/kotlin/com/faire/shipments/`
- `backend/backend-orders/src/main/kotlin/com/faire/orders/` (checkout DTF)
- `core/core-shipments/src/main/kotlin/com/faire/shipments/`

Search based on sub-type:

- general_dtf: "Avalara", "AvalaraClient", "TaxCalculation", "VAT", "GST", "DutyCalculation"
- upfront_dtf: "UpfrontDtf", "DDP", "DeliveredDutyPaid"
- tariff_codes: "TariffCode", "HTSCode", "HSCode", "ProductClassification"
- trade_agreements: "CUSMA", "USMCA", "TradeAgreement"

Look for recent PRs (last 30 days). Limit suspected_code_areas to the 2 most relevant files.

---

## Operation: correlate_logs

Depends on: analyze_code.

Correlate the DTF defect with production logs and Avalara API responses.

1. Search Datadog logs for DTF-related errors: Avalara API errors (HTTP 4xx/5xx, Avalara error codes, timeouts), tax calculation failures, duty calculation errors, upfront_dtf checkout errors, stack traces matching suspected code areas.

2. Quantify impact: affected retailers and brands (use `@session.retailer.token` / `@session.brand.token`), first occurrence, error count.

3. Check monitors and dashboards related to tax calculation or Avalara.

4. Production only.

---

## Operation: synthesize_rca_report

Depends on: correlate_logs.

Synthesize DTF investigation into a concise RCA report.

Output guidelines:

- Confidence: high (code+logs agree), medium (one conclusive), low (insufficient evidence)
- Distinguish external Avalara failures from internal calculation bugs
- Ownership is Shipping
