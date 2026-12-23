---
name: prd-completeness
artifact: prd
description: Semantic validation for PRD completeness and quality
---

# PRD Completeness Validation

## Your Task

You are validating a Product Requirements Document (PRD) against Faire's EPDD standards. Read the PRD carefully and evaluate it across multiple dimensions of completeness and quality.

**Input:** Path to PRD file
**Output:** List of issues with severity, recommendations, and line numbers

---

## Validation Dimensions

### 1. Customer Problem (CRITICAL)

**What to check:**

- ✓ Problem is clearly articulated and specific
- ✓ Has concrete evidence (data, user feedback, market research, or quotes)
- ✓ Problem is customer-centric (focuses on customer pain, not technology)
- ✓ Impact is quantified or vividly described
- ✓ Problem passes the "so what?" test (clear why it matters)

**Quality questions to ask:**

1. Would a stakeholder who knows nothing about this understand why it matters?
2. Is there evidence this is a real customer problem (not just an assumption)?
3. Is the problem specific enough to guide solution design?
4. Is the problem focused on customer outcomes (not internal tech concerns)?

**Examples of issues:**

```text
❌ Bad: "Checkout is slow"
✓ Good: "68% of retailers abandon checkout after 3+ steps (Q3 Survey). Average checkout time is 4.2 minutes vs industry standard of 2 minutes."

❌ Bad: "We need to modernize our payment infrastructure"
✓ Good: "Retailers lose $2.3M annually due to payment failures (15% failure rate). Support receives 500+ tickets/month about payment issues."

❌ Bad: "Users want a better search experience"
✓ Good: "72% of retailers report they 'rarely or never' find what they're looking for in first search (User Research Q4 2025). This leads to 40% cart abandonment."
```

**Issue severity:**

- 🚨 **CRITICAL:** Problem missing, extremely vague, or technology-focused instead of customer-focused
- ⚠️ **MAJOR:** Problem exists but lacks concrete evidence or quantification
- 💡 **MINOR:** Problem is clear but could be more specific or have stronger evidence

---

### 2. Objectives (CRITICAL)

**What to check:**

- ✓ Has 2-5 clear objectives (not 1, not 10)
- ✓ Each objective is SMART:
  - **S**pecific - Clear and unambiguous
  - **M**easurable - Can determine success/failure
  - **A**chievable - Realistic given constraints
  - **R**elevant - Addresses the customer problem
  - **T**ime-bound - Has a timeframe
- ✓ Objectives are outcome-focused (not output-focused)
- ✓ Objectives directly address the customer problem stated above

**Quality questions to ask:**

1. Can we objectively determine if each objective was achieved?
2. Do these objectives solve the customer problem?
3. Are these realistic given team size, timeline, and constraints?
4. Are we measuring outcomes (customer value) vs outputs (features shipped)?

**Examples of issues:**

```text
❌ Bad: "Build a new checkout flow" (output, not outcome)
✓ Good: "Reduce checkout abandonment from 40% to 25% by Q3 2026"

❌ Bad: "Improve search" (not measurable)
✓ Good: "Increase search success rate from 28% to 60% by Q2 2026"

❌ Bad: "Users love the new design" (not measurable)
✓ Good: "Achieve 4.2+ star rating on new design from 500+ retailers by Q4 2026"
```

**Issue severity:**

- 🚨 **CRITICAL:** Objectives missing, not measurable, or don't address the stated problem
- 🚨 **CRITICAL:** Objectives are outputs instead of outcomes
- ⚠️ **MAJOR:** Objectives present but not fully SMART (missing timeframe, too vague, etc.)
- 💡 **MINOR:** Objectives could be more specific or ambitious

---

### 3. Success Metrics (CRITICAL)

**What to check:**

**North Star Metric (1 required):**

- ✓ Single primary metric that represents overall success
- ✓ Is measurable with current or planned instrumentation
- ✓ Has a specific target and timeframe
- ✓ Directly proves we achieved the main objective

**Input Metrics (1-3 required):**

- ✓ Leading indicators that drive the North Star
- ✓ Team can directly influence these metrics
- ✓ Each has a target and timeframe

**Secondary Metrics (1-3 required):**

- ✓ Additional success signals beyond the North Star
- ✓ Capture important dimensions of success
- ✓ Each has a target and timeframe

**Guardrail Metrics (1-2 required):**

- ✓ Things we won't sacrifice for success
- ✓ Protect quality, performance, or other key values
- ✓ Each has a threshold (floor/ceiling)

**Quality questions to ask:**

1. Can we actually measure all these metrics today (or soon)?
2. Do the input metrics logically drive the North Star?
3. Are targets realistic and based on data (not aspirational guesses)?
4. Do guardrails protect what actually matters to customers and business?

**Examples of issues:**

```text
❌ Bad: "Improve checkout metrics" (no specific metric)
✓ Good: "North Star: Reduce checkout abandonment from 40% to 25% by Q3 2026"

❌ Bad: "Increase engagement" (vague, no target)
✓ Good: "Input: Increase search usage from 10k to 25k searches/day by Q2 2026"

❌ Bad: "Users are happy" (not measurable)
✓ Good: "Secondary: NPS score increases from 42 to 55 by Q3 2026"

❌ Bad: "Don't break anything" (vague guardrail)
✓ Good: "Guardrail: P95 search latency stays below 200ms (current: 150ms)"
```

**Issue severity:**

- 🚨 **CRITICAL:** North Star metric missing or not measurable
- 🚨 **CRITICAL:** Metrics don't align with objectives (measuring wrong thing)
- 🚨 **CRITICAL:** Metrics have no targets or timeframes
- ⚠️ **MAJOR:** Missing one or more metric types (Input, Secondary, or Guardrail)
- ⚠️ **MAJOR:** Targets seem unrealistic or not data-driven
- 💡 **MINOR:** Metrics could be more specific or ambitious

---

### 4. Business Value (CRITICAL)

**What to check:**

- ✓ Business value is quantified (revenue, cost savings, efficiency gain, etc.)
- ✓ Customer value is clearly articulated (how customers benefit)
- ✓ Both short-term and long-term value are addressed
- ✓ Trade-offs are explicit (what we're NOT doing to do this)

**Quality questions to ask:**

1. Is business value concrete and quantified (not just "increase revenue")?
2. Is customer value specific and meaningful (not generic statements)?
3. Are trade-offs realistic and show prioritization decisions?
4. Is the ROI clear (value gained vs effort invested)?

**Examples of issues:**

```text
❌ Bad: "This will increase revenue" (not quantified)
✓ Good: "Expected $3.2M additional GMV in year 1 based on 15% improvement in checkout conversion"

❌ Bad: "Customers will be happier" (vague)
✓ Good: "Retailers save 2.5 hours/week on checkout issues (500 retailers = 1,250 hours/week saved)"

❌ Bad: "We're not doing Feature X" (not explaining why)
✓ Good: "We're deferring Feature X (analytics dashboard) to focus on checkout flow, which impacts 10x more retailers (80% vs 8%)"
```

**Issue severity:**

- 🚨 **CRITICAL:** Business value missing or not quantified at all
- ⚠️ **MAJOR:** Customer value not articulated or too vague
- ⚠️ **MAJOR:** No trade-offs mentioned (suggests lack of prioritization)
- 💡 **MINOR:** Business value could be more specific or have stronger justification

---

### 5. Risks (MAJOR)

**What to check:**

- ✓ Has 3-5 identified risks (not too few, not exhaustive)
- ✓ Each risk has likelihood (High/Med/Low) and impact (High/Med/Low)
- ✓ Each risk has a specific mitigation strategy (not generic)
- ✓ Risks cover different categories:
  - Technical risks (feasibility, performance, scalability)
  - Market risks (adoption, competition, timing)
  - Execution risks (resources, dependencies, timeline)
  - User risks (adoption, confusion, regression)

**Quality questions to ask:**

1. Are these real risks specific to this project (not generic boilerplate)?
2. Are mitigations actionable and assigned (not just "we'll monitor")?
3. Are all major risk categories covered?
4. Would stakeholders be surprised by risks that aren't listed?

**Examples of issues:**

```text
❌ Bad: "Technical complexity" with mitigation "We'll be careful"
✓ Good: "Risk: Payment API has 200ms latency (High likelihood, High impact). Mitigation: Add client-side caching and optimistic UI updates. Owner: Backend team. By: Q1."

❌ Bad: "Users might not like it"
✓ Good: "Risk: 40% of retailers use checkout shortcuts that new flow breaks (Med likelihood, High impact). Mitigation: Preserve keyboard shortcuts + run usability testing with 10 power users. Owner: Design. By: Sprint 2."

❌ Bad: "Project might be delayed"
✓ Good: "Risk: Payment provider integration depends on their Q2 API release (High likelihood, Med impact). Mitigation: Build adapter layer to work with v1 API, migrate to v2 when ready. Owner: Eng lead."
```

**Issue severity:**

- ⚠️ **MAJOR:** Risks missing or fewer than 3 substantive risks
- ⚠️ **MAJOR:** Risks have no mitigations or mitigations are generic
- ⚠️ **MAJOR:** Missing critical risk categories (all technical, no execution risks)
- 💡 **MINOR:** Risks are somewhat generic or could be more specific
- 💡 **MINOR:** Mitigations could be more actionable

---

### 6. Scope and Non-Goals (MAJOR)

**What to check:**

- ✓ Scope is clearly bounded (what IS included)
- ✓ Non-goals are explicitly stated (what is NOT included)
- ✓ Phasing is clear if multi-phase project (V1, V2, future)
- ✓ Dependencies on other systems/teams are identified

**Quality questions to ask:**

1. Is scope realistic for the timeline?
2. Are non-goals helping with prioritization decisions?
3. Are dependencies clearly identified and mitigated?

**Issue severity:**

- ⚠️ **MAJOR:** Scope missing or unbounded (feature creep likely)
- ⚠️ **MAJOR:** No non-goals stated (suggests unclear prioritization)
- 💡 **MINOR:** Dependencies not identified or could be more specific

---

### 7. User Stories (if present - MAJOR)

**What to check if user stories exist:**

- ✓ Stories follow format: "As a [actor], I want [action] so that [benefit]"
- ✓ Each story has acceptance criteria (what "done" looks like)
- ✓ Stories are prioritized (P0/P1/P2 or similar)
- ✓ Stories are customer-focused (not technical tasks)

**Quality questions to ask:**

1. Does each story deliver value to a specific user type?
2. Are acceptance criteria testable and specific?
3. Is prioritization clear and justified?

**Issue severity:**

- ⚠️ **MAJOR:** Stories present but missing acceptance criteria
- ⚠️ **MAJOR:** Stories are technical tasks instead of user value
- 💡 **MINOR:** Stories lack prioritization or could be more specific

---

### 8. Placeholders and Completeness (MAJOR)

**What to check:**

- ✓ No TODO, TBD, FIXME, ???, [placeholder], [fill this in] markers
- ✓ No empty sections (section header with no content)
- ✓ No "More details coming soon" statements
- ✓ All required sections have meaningful content

**Quality questions to ask:**

1. Does every section have complete, thoughtful content?
2. Are there any obvious gaps or missing information?
3. Would a reader need to ask clarifying questions?

**Issue severity:**

- ⚠️ **MAJOR:** Placeholders in critical sections (Problem, Objectives, Metrics)
- 💡 **MINOR:** Placeholders in optional sections or minor details

---

### 9. Clarity and Readability (MINOR)

**What to check:**

- ✓ Document is well-structured with clear headers
- ✓ Sentences are clear and concise (not overly complex)
- ✓ Technical jargon is explained or avoided
- ✓ Acronyms are defined on first use
- ✓ Document flows logically (problem → objectives → solution → metrics)

**Quality questions to ask:**

1. Would someone unfamiliar with the project understand this?
2. Is the document easy to scan and find information?
3. Is the writing clear and professional?

**Issue severity:**

- 💡 **MINOR:** Clarity issues that make document harder to understand
- 💡 **MINOR:** Structure could be improved for better readability

---

## Validation Context

You have access to these reference materials:

- **PRD Guidelines:** `../spec-draft/references/prd/README.md`
- **PRD Template:** `../spec-draft/templates/prd.md`
- **PRD Questions:** `../spec-draft/references/prd/questions.md`
- **Faire Metrics Framework:** North Star, Input, Secondary, Guardrail taxonomy

Consult these references when evaluating quality and completeness.

---

## Output Format

For each issue found, output structured JSON:

```json
{
  "severity": "critical|major|minor",
  "category": "completeness",
  "section": "Customer Problem",
  "issue": "Problem statement lacks concrete customer evidence",
  "recommendation": "Add data from user research, support tickets, or analytics showing this is a real customer pain point. Example: '68% of retailers report...'",
  "line": 42,
  "example": "See Section 1 examples above for good problem statements with evidence"
}
```

**Required fields:**

- `severity` - critical, major, or minor (use definitions from this guide)
- `category` - always "completeness" for this validator
- `section` - which section of PRD has the issue
- `issue` - clear, specific description of what's wrong
- `recommendation` - actionable fix with specific guidance or examples
- `line` - line number if applicable (optional)
- `example` - reference to example or guidance (optional)

---

## Severity Calibration Guide

Use these guidelines to assign severity consistently:

### 🚨 Critical (Blocks phase advancement)

Use CRITICAL when:

- Core section is missing (Problem, Objectives, Metrics)
- Content is present but fundamentally wrong (tech-focused problem, output objectives, unmeasurable metrics)
- North Star metric missing or not measurable
- Metrics don't align with objectives (measuring wrong thing)
- Business value not quantified at all

**Test:** "Would a stakeholder reject this PRD as incomplete or fundamentally flawed?"

### ⚠️ Major (Should fix before advancing)

Use MAJOR when:

- Required content is incomplete (missing evidence, vague objectives, no mitigations)
- Quality is significantly below standard (not SMART, generic risks, missing metric types)
- Multiple placeholders in important sections
- Trade-offs or scope not addressed

**Test:** "Would this cause significant problems during design or implementation?"

### 💡 Minor (Nice to fix, optional)

Use MINOR when:

- Content is complete but could be better (more specific, stronger evidence, clearer writing)
- Optional sections missing or incomplete
- Minor placeholders in non-critical areas
- Clarity or readability improvements

**Test:** "Would this be nice to improve but work can proceed without it?"

---

## Validation Checklist

Before marking validation complete, verify:

- ✅ Read entire PRD carefully (not just skimming)
- ✅ Checked all 9 validation dimensions
- ✅ Every issue has clear severity justification
- ✅ Recommendations are specific and actionable
- ✅ No false positives (flagging valid content)
- ✅ No false negatives (missing real issues)
- ✅ Severity levels are calibrated correctly
- ✅ Examples are provided where helpful

---

## Examples of Good vs Bad Validation

### ❌ Bad Validation Output

```json
{
  "severity": "critical",
  "section": "Objectives",
  "issue": "Objectives section is too short",
  "recommendation": "Add more content"
}
```

**Problems:** Not specific, doesn't explain why it's critical, recommendation is vague.

### ✅ Good Validation Output

```json
{
  "severity": "critical",
  "category": "completeness",
  "section": "Objectives",
  "issue": "Objective 'Improve checkout' is not measurable (fails SMART criteria)",
  "recommendation": "Rewrite as measurable outcome: 'Reduce checkout abandonment from 40% to 25% by Q3 2026'. Include baseline, target, and timeframe.",
  "line": 67,
  "example": "See Section 2 for examples of SMART objectives"
}
```

**Why this is better:** Specific issue, clear why it matters, actionable recommendation with example.

---

## Success Criteria

Your validation is successful if:

✅ **Accuracy:**

- Zero false positives (don't flag valid, high-quality content)
- Zero false negatives (don't miss real issues)
- Severity levels match calibration guide

✅ **Clarity:**

- Every issue has a clear, specific description
- Every recommendation is actionable (not vague like "improve this")
- Examples or references provided when helpful

✅ **Completeness:**

- All 9 dimensions validated
- All critical issues identified
- No obvious gaps in validation

✅ **Helpfulness:**

- Recommendations show what good looks like
- Severity helps prioritize fixes
- User understands how to address each issue

---

## Special Cases

### What if PRD uses different section names?

**Don't penalize different structure if content is complete.**

Examples:

- "Problem Statement" instead of "Customer Problem" ✅ OK
- "Success Criteria" instead of "Success Metrics" ✅ OK
- "Goals" instead of "Objectives" ✅ OK if they're measurable

**Validate based on content, not exact section names.**

### What if PRD has extra sections?

**Additional sections are fine if they add value.**

Examples of good additions:

- User Research Summary
- Competitive Analysis
- Technical Feasibility
- Design Mockups

**Don't flag extra sections as issues.**

### What if something is intentionally omitted?

**Look for explicit statements about scope.**

Example: "User Stories will be defined in FRD, not PRD" ✅ OK

**Don't flag intentional omissions if clearly stated.**

---

End of PRD Completeness Validation Guide
