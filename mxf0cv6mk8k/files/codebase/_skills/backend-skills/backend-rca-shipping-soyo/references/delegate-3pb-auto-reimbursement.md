# SOYO RCA: 3PB vs auto-reimbursement delegation

Use with `.agents/skills/backend-rca-shipping-soyo/SKILL.md`. This file holds the full **skill** delegation rules (which `backend-rca-shipping-*` skills to run), tie-break, JSON field copy list, and validation notes so the main skill stays short.

## Decision table

Evaluate from **ticket title, description, labels, and comments**:

| Condition                                                                                                                                                                                                                                                              | Action                                                                                                                                               |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| **3PB indicators** (invoice, reconciliation, carrier invoice, UPS whitelist, FedEx account mapping, third-party billing, 3PB enrollment, label billed to Faire’s account) and **not** primarily about reimbursement payout amount                                      | Invoke the **[backend-rca-shipping-3pb](../../backend-rca-shipping-3pb/SKILL.md)** skill; store JSON as `result_3pb`.                                |
| **Auto-reimbursement indicators** (`ENABLE_AUTO_REIMBURSEMENT`, reimbursement amount wrong, payout blocked, Faire rate vs brand cost, ShipWithFaireCarrierInfos, SOYO + UPS/FedEx + Faire-funded free shipping) and ticket is **not** primarily invoice/reconciliation | Invoke the **[backend-rca-shipping-auto-reimbursement](../../backend-rca-shipping-auto-reimbursement/SKILL.md)** skill; store JSON as `result_auto`. |
| **Both** keyword sets apply                                                                                                                                                                                                                                            | Invoke **both** skills (two runs). Then apply **tie-break** below.                                                                                   |
| **Neither** applies                                                                                                                                                                                                                                                    | Skip both delegates; synthesize SOYO-only.                                                                                                           |

## Tie-break when both return `skipped=false`

1. If ticket text matches **3PB billing/reconciliation** keywords: **invoice**, **reconciliation**, **carrier bill**, **invoice mismatch**, **whitelist**, **account mapping**, **3PB**, **third-party billing** (carrier-account sense) → use **`result_3pb`** as the final delegate output.
2. Else if it matches **auto-reimbursement** keywords: **reimburse**, **reimbursement**, **payout**, **ENABLE_AUTO_REIMBURSEMENT**, **Faire rate**, **cost cap**, **blocked payout** → use **`result_auto`**.
3. Else (ambiguous) → **default to `result_3pb`** for the final RCA payload; add to **`next_steps`**: confirm with team whether billing/reconciliation or reimbursement payout is primary.

## Fields to copy from delegate JSON

Each specialist returns one object (e.g. `run_3pb_rca` / `run_auto_reimbursement_rca`). After tie-break, copy **one** specialist’s object **verbatim** for these keys:

`skipped`, `skip_reason` (if present), `needs_code_change`, `affected_area`, `issue_type`, `confidence`, `most_likely_root_cause`, `suspected_files`, `next_steps`, `who_should_own`.

Do **not** merge conflicting `most_likely_root_cause` values from both specialists.

## Validation and troubleshooting

- If both specialists return `skipped=false`: note `WARNING: both 3PB and auto-reimbursement specialists returned skipped=false; applied tie-break` in the report body or logs.
- If both return `skipped=true` but the ticket mentions both domains: re-check keywords; retry the stronger match once; if still unclear, SOYO-only synthesis and add **`missing_info`**.
