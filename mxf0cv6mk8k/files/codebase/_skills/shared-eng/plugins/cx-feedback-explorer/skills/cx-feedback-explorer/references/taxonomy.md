# Classification taxonomy

## Shared schema (same for every topic)

| Field                        | Values                              | Rule                                                                                                                                                                                                                                                      |
| ---------------------------- | ----------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `bucket`                     | `product` / `gtm`                   | product = fixing it needs a product/engineering change. gtm = it's about whether the account keeps doing business on Faire (hesitation, cancellation, refusal to adopt, churn). Retailer "too expensive" → gtm. "System said X, reality was Y" → product. |
| `sentiment`                  | `Negative` / `Neutral` / `Positive` | Questions, setup requests and how-does-this-work are Neutral even when the underlying thing is a problem.                                                                                                                                                 |
| `blocker`                    | boolean                             | true only for: order cancelled / abandoned / not placed; adoption refused; explicit claim of lost sales; membership cancelled because of the issue.                                                                                                       |
| `excluded` + `excludeReason` | see codes                           | Excluded rows stay in the dataset and are shown on demand.                                                                                                                                                                                                |

### Exclusion codes

| Code            | Use for                                                                                                                                                       |
| --------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `X_<COLLISION>` | The topic-specific concept collision found in Step 1 (shipping: `X_DATE` = "estimated shipping _date_"). Name it per topic.                                   |
| `X_OUTBOUND`    | Faire-authored: CX follow-ups ("Hi X, this is Y from Faire…"), status requests to brands, agent-only boilerplate where the user's words don't touch the topic |
| `X_BOILER`      | Order-confirmation / template email text containing the phrase                                                                                                |
| `X_OFFTOPIC`    | Any other keyword collision; user intent is elsewhere                                                                                                         |
| `X_DUP`         | Same account, same issue, same day — keep the richest record                                                                                                  |

## Per-topic theme registries

Each topic has its own registry: 5–9 themes `{id, label, bucket, desc}`, versioned. **Reuse on rerun.** Add a theme only when ≥ 5 new rows genuinely don't fit; then bump the minor version and say so on the page. Renaming or merging themes is a major version and requires re-classifying history — avoid.

### `shipping-cost-estimates` — v1.0 (2026-09-01, 141 kept rows)

| id         | label                                    | bucket  | desc                                                                                                                |
| ---------- | ---------------------------------------- | ------- | ------------------------------------------------------------------------------------------------------------------- |
| P_NOVIS    | No estimate visible before commit        | product | Retailer sees TBD / must enter payment first; brand cannot preview what the retailer sees; new sellers cannot test. |
| P_MISMATCH | Estimate ≠ final charge                  | product | Checkout/cart estimate differs materially from the invoiced or actual shipping charge.                              |
| P_ORIGIN   | Ship-from origin, duties & VAT           | product | Estimate reflects wrong warehouse/origin, or duties/VAT/customs missing, wrong or confusing alongside it.           |
| P_WEIGHT   | Weight / dimension / pack-size inputs    | product | Inflated by volumetric vs actual weight, case-pack vs consolidated packing, tester/sample weights, split boxes.     |
| P_FREESHIP | Free-shipping / Insider not reflected    | product | An estimate is shown even though the order should qualify for Insider or brand free shipping.                       |
| P_HOWTO    | How estimates work (setup & explanation) | product | Neutral questions about calculation or configuring flat vs estimated shipping.                                      |
| G_DETER    | High estimate deters or cancels orders   | gtm     | Retailer hesitates, abandons or cancels because the estimate is high; brand attributes lost sales to estimates.     |
| G_ADOPT    | Blocks Ship with Faire adoption          | gtm     | Brand will not adopt Ship with Faire because estimates are not visible or trustworthy.                              |

Collision code for this topic: `X_DATE` — "estimated shipping date/time/window/timeline" (delivery timing). Negative pattern: `regexp_like(text, '.*estimated shipping (date|time|window|timeline)s?.*', 'i')` — note this removes rows that _also_ discuss cost in the same message; in the shipping run every one of the 145 was read and none did.

### `fulfillment-fbf` — v1.1 (2026-09-01, 161 kept rows; v1.0 + `P_CAPABILITY`)

| id           | label                                                                                                                                                                        | bucket  |
| ------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------- |
| P_SYNC       | Order/inventory sync, status & editability                                                                                                                                   | product |
| P_DELIVERY   | Delivery, damage & missing-item outcomes                                                                                                                                     | product |
| P_WAREHOUSE  | Warehouse receiving & operations                                                                                                                                             | product |
| P_FEES       | Fee & invoice transparency                                                                                                                                                   | product |
| P_METRICS    | Performance-metrics attribution                                                                                                                                              | product |
| P_ONBOARD    | Onboarding, CS handoff & policy clarity                                                                                                                                      | product |
| P_CAPABILITY | Program capability gaps (cold-chain, minimums, customisation, bundles, expedite, inserts, mobile acceptance, selective enrolment) — **added v1.1**, 18 rows fit nothing else | product |
| G_COST       | Program cost vs self-fulfilment / other 3PLs                                                                                                                                 | gtm     |
| G_ATTRITION  | Reliability-driven attrition away from FBF                                                                                                                                   | gtm     |

Keywords: `fulfilled by faire`, `fulfillment by faire`, `fulfilment by faire`, `\bFBF\b`. **Not** `shipbob` (438 operational hits). Negative pattern in SQL: `not like '%fulfilled by faire support request from messenger%'`. Collision code: `X_ADMIN`.

Previous registry text (v1.0, from the earlier FBF dashboard):

Order/inventory sync, status & editability across FBF and ShipBob · Delivery, damage & missing-item outcomes · Warehouse receiving & operations (labels, dock appointments) · Fee & invoice transparency · Performance-metrics attribution (FBF errors count against the brand) · Onboarding, CS handoff & policy clarity · [gtm] Program cost vs self-fulfilment/other 3PLs · [gtm] Reliability-driven attrition away from FBF. Collision to exclude: the literal phrase "fulfilled by faire" as an order-status descriptor in auto-generated Messenger templates (46 of 108 raw rows in that run) — do **not** use the bare token `fbf` (matches `fbf_queue`, `fbf_invoice`, order codes).
