# PRD Reference Guide

Reference for creating Product Requirements Documents (PRDs) following Faire's EPDD process.

---

## Faire PRD Principles

| Principle                    | Guideline                                               | Why                                                  |
| ---------------------------- | ------------------------------------------------------- | ---------------------------------------------------- |
| **Lead with Customer Needs** | Customer impact narrative first, then business strategy | We build for users, not internal process             |
| **Be Consumable**            | <2,000 words, high-level view                           | Quick decision-making and alignment, not detail dump |
| **Be Knowledge Hub**         | Link to design, eng specs, GTM plans                    | Single source of truth for cross-functional work     |

**Target:** Under 2,000 words (use appendix for additional details)

---

## What is a PRD?

A **Product Requirements Document (PRD)** is a source-of-truth project outline defining:

- Customer needs
- Business impact
- Historical context
- Company strategy alignment

**Used by:** EPDD teams for strategy alignment and transparency on what, why, and how.

**Living Document:** Evolves from Understand → Explore → Implement → Launch → Analyze phases.

---

## Quality Standards

### Quality Characteristics

- ✅ Customer-focused narrative (non-jargon language)
- ✅ Evidence-backed (3-5 pieces of data)
- ✅ Measurable (North Star, Input, Secondary, Guardrail metrics)
- ✅ Technology-agnostic (no frameworks, languages, databases)
- ✅ Cross-functional (readable by PM, Design, Eng, Data)
- ✅ Consumable (<2,000 words)

---

## Metrics Framework

Every PRD defines success using four metric types:

| Metric Type    | Purpose                      | Example                                  | How to Define                                      |
| -------------- | ---------------------------- | ---------------------------------------- | -------------------------------------------------- |
| **North Star** | Primary success indicator    | "Increase brand signups by 20%"          | "If this succeeds, what ONE metric matters most?"  |
| **Input**      | Leading indicator we control | "Increase onboarding completion 60%→75%" | "What can we directly change to drive North Star?" |
| **Secondary**  | Additional positive outcomes | "Reduce time-to-first-order by 20%"      | "What other benefits might we see?"                |
| **Guardrail**  | Metrics to protect           | "Maintain NPS above 40"                  | "What could accidentally get worse?"               |

### Metric Quality Checklist

All metrics must be:

- [ ] **Measurable** - Can track via experiments/analytics
- [ ] **Specific** - Has concrete target or threshold
- [ ] **Tied to customer value** - Relates to customer outcomes
- [ ] **Trackable** - Have/can build instrumentation
- [ ] **Time-bound** - Implicit or explicit timeframe

### Common Mistakes

| Too Vague            | Specific (Good)                                            |
| -------------------- | ---------------------------------------------------------- |
| "Improve experience" | "Increase NPS from 35 to 45"                               |
| "Increase signups"   | "Increase signups by 20%"                                  |
| Tracking 15 metrics  | 1 North Star + 1-2 Inputs + 1-2 Secondary + 1-2 Guardrails |

---

## User Story Guidelines

### Format

```text
As a {user type}, I want to {action} so I can {outcome}.
```

| Component     | Description            | Example                          |
| ------------- | ---------------------- | -------------------------------- |
| **User Type** | Who is this for?       | "small retailer", "new brand"    |
| **Action**    | What do they want?     | "filter brands by category"      |
| **Outcome**   | Why do they want this? | "quickly find relevant products" |

### Quality Checklist

- [ ] Identifies specific user type (not generic "user")
- [ ] Describes concrete action (not vague)
- [ ] Explains value/outcome (the "so I can" part)
- [ ] Is independently valuable (can deliver alone)
- [ ] Is testable (can verify it works)

### Prioritization

| Priority | Description                | Criteria                                                                           |
| -------- | -------------------------- | ---------------------------------------------------------------------------------- |
| **P1**   | Must-have for MVP          | Affects majority, solves critical pain, blocks other features, high business value |
| **P2**   | Important but not blocking | Affects subset, improves experience, independent, moderate value                   |
| **P3**   | Nice-to-have               | Polish/optimization, low immediate value, can defer                                |

---

## Design Thinking

### How Might We (HMW) Statements

**Format:** "How might we {opportunity}?"

**Good HMW characteristics:**

- Broad enough for creativity
- Specific enough to be actionable
- Customer-focused (not tech-focused)
- Opportunity-framed (not problem-focused)
- Open-ended (multiple solutions possible)

**Examples:**

- ✅ "How might we help retailers quickly find brands that match their needs?"
- ❌ "How might we add a search filter?" (too solution-specific)
- ❌ "How might we improve the experience?" (too vague)

### Design Principles

**Format:** Brief statement + explanation + trade-off example

**Example:**

```markdown
**Keep It Simple for Retailers**
Optimize for speed of discovery above all else. Retailers should find and order in <2 minutes.
Trade-off: Skip advanced filters in MVP for smart defaults.
```

**Creating Principles:**

1. Identify trade-offs (repeated decisions)
2. State your position (clear stance)
3. Explain the why (2-3 sentences)
4. Provide examples (concrete trade-offs resolved)

---

## Process Overview

### Phase 1: Understanding the Opportunity (5 questions)

Extract customer problem, business value, success criteria.

**Key questions:**

1. Customer problem (who, what pain, evidence)
2. Target users (segment, size, value)
3. Objectives (primary + secondary goals)
4. Success metrics (North Star, Input, Secondary, Guardrail)
5. Key risks (what might prevent success)

**Principle:** Focus on WHAT and WHY, not HOW (technology-agnostic).

### Phase 2: Exploring the Solution (3 questions)

Define user journey, design principles, solution direction.

**Key questions:** 6. User journey (3-5 user stories in proper format) 7. Design principles (2-3 principles with trade-offs) 8. Solution direction (current problem → proposed improvement)

### Phase 3: Refining Scope (2 questions)

Define clear boundaries.

**Key questions:** 9. Scope definition (platforms, geographies, users, money flows) 10. Edge cases (unusual scenarios and handling)

### Phase 4: Progressive Refinement (First-Time Only)

Identify gaps, ask 1-2 targeted follow-ups for clarification.

**Only runs for first-time PRD creation** (not during regeneration).

**Total budget: 10 questions** (5 + 3 + 2 for core, 1-2 for refinement)

---

## Validation Checklist

See `validation.md` for complete checklist. Key items:

### Understand Phase

- [ ] Customer problem articulated (non-jargon)
- [ ] 3-5 pieces of evidence
- [ ] Business value quantified
- [ ] Objectives defined
- [ ] Success metrics (N/I/S/G) with targets
- [ ] Key risks with mitigation

### Explore Phase

- [ ] HMW statements (3-5)
- [ ] Current experience documented
- [ ] User journey (3+ user stories)
- [ ] Design principles (2-3)
- [ ] Solution direction (current → proposed)

### Refine Phase

- [ ] In scope defined (platforms, geographies, users)
- [ ] Out of scope with rationale
- [ ] Edge cases considered

### Quality

- [ ] Technology-agnostic throughout
- [ ] Cross-functional readable
- [ ] Customer-focused
- [ ] Measurable success criteria
- [ ] User stories independently valuable
- [ ] Under 2,000 words

---

## Common Pitfalls

### Don't

- ❌ Include technology decisions (frameworks, DBs)
- ❌ Write for engineers only (jargon-heavy)
- ❌ Create vague success criteria ("improve UX")
- ❌ Skip evidence (just claim problem exists)
- ❌ Make user stories too large/dependent
- ❌ Define solution in implementation detail
- ❌ Exceed 2,000 words (use appendix)
- ❌ Skip HMW statements
- ❌ Forget to define out of scope

### Do

- ✅ Lead with customer narrative
- ✅ Provide concrete evidence (charts, quotes)
- ✅ Define measurable success metrics
- ✅ Keep user stories independent and valuable
- ✅ Use "As a... I want... so I can..." format
- ✅ Frame problems as HMW opportunities
- ✅ Document design principles
- ✅ Clearly define scope boundaries
- ✅ Stay technology-agnostic
- ✅ Write for cross-functional audience

---

## Communication Guidelines

**Proactive Suggestions:**

- Summarize feature back before questions
- Suggest customer pain points
- Propose success metrics aligned with goals
- Flag if scope seems too large/unclear

**Clarification Approach:**

- Ask about customer evidence, not implementation
- Ask about business metrics, not tech architecture
- Offer options with trade-offs
- Never ask about technology choices (that's EDD)

**After Writing:**

- Show summary: problem, objective, North Star
- List user stories and priorities
- Highlight key risks
- Suggest next steps (design exploration, research, stakeholder review)

---

## Templates & Additional References

- **Template:** `template.md`
- **Questions:** `questions.md`
- **Validation:** `validation.md` (comprehensive checklist)
