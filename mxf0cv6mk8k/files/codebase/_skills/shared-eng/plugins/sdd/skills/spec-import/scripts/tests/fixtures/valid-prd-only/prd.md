---
references:
  - https://www.notion.so/faire/Example-PRD
last_modified_at: "2026-04-01T10:00:00Z"
---

# PRD: Retailer Reorder Reminders

**Pillar:** Retailer Growth
**Pod:** Retailer Reorder

---

## Opportunity

### Opportunity Statement

Enable retailers to receive timely reorder reminders based on past purchase patterns,
reducing stockout risk and increasing repeat GMV.

## Customer Problem

### Current Experience

Retailers manually track inventory levels and reorder timing.

### Pain Points

**Primary Pain Point:**
Retailers forget to reorder best-selling products until they run out.

**Secondary Pain Points:**

- No visibility into optimal reorder timing
- Manual tracking is error-prone
- Missed reorder windows lead to lost sales

### Evidence

1. **Support tickets:** 15% of retailer support tickets mention stockouts
2. **Analytics:** Average retailer reorders 12 days after optimal window
3. **User research:** "I wish Faire would tell me when to reorder" — 8 of 10 interviewed retailers

---

## Business Value

### Opportunity Size

**Affected Users:** 50,000+ active retailers
**Current State Metrics:** 35% of retailers experience preventable stockouts monthly
**Market Opportunity:** $2M incremental GMV from timely reorders

### Why This Matters

**To Customers:**
Fewer stockouts, smoother inventory management.

**To Business:**
Higher repeat purchase rate, increased retailer retention.

---

## Objectives

### Primary Objective

Reduce preventable stockouts by 40% within 6 months of launch.

### Secondary Objectives

- Increase reorder rate by 15%
- Improve retailer NPS by 5 points

---

## Success Metrics

### North Star Metric

**Metric:** Reorder conversion rate from reminder
**Target:** 25% click-to-reorder within 48 hours
**Rationale:** Direct measure of reminder effectiveness

### Input Metrics

**Metric:** Reminder open rate
**Target:** 60%
**Rationale:** Users must see reminders to act on them

### Guardrail Metrics

**Metric:** Reminder opt-out rate
**Threshold:** Below 5%
**Rationale:** High opt-out signals notification fatigue

---

## Target Users

### Primary Users

**User Type:** Active Retailers
**Characteristics:**

- Placed 3+ orders in the last 6 months
- Carry inventory of perishable or fast-moving goods

**Why They Matter:** Highest likelihood to benefit from reorder reminders

---

## Key Risks

### Risk 1: Notification Fatigue

**Description:** Too many reminders may cause opt-outs
**Impact:** Medium
**Mitigation:** Frequency caps and smart timing based on purchase patterns

---

## Constraints

### Technical Constraints

Existing notification infrastructure must support new reminder channel.

---

## Dependencies

### Internal Dependencies

- Retailer order history API (Order Writing pod)
- Push notification service (Mobile Core pod)
