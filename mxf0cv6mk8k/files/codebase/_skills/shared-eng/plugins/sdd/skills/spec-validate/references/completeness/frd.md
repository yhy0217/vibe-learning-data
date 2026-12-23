---
name: frd-completeness
artifact: frd
description: Semantic validation for FRD completeness and quality
---

# FRD Completeness Validation

## Your Task

You are validating a Functional Requirements Document (FRD) against Faire's EPDD standards. The FRD bridges the gap between PRD (why) and EDD (how) by defining **what** the system should do from a user's perspective.

**Input:** Path to FRD file (and optionally PRD for alignment checking)
**Output:** List of issues with severity, recommendations, and line numbers

---

## Validation Dimensions

### 1. Actors (CRITICAL)

**What to check:**

- ✓ Has 1-5 clearly defined actors (user types/roles)
- ✓ Each actor has a clear description (who they are, what they do)
- ✓ Actors are user-centric (not system components)
- ✓ All actors relevant to the solution are identified

**Quality questions to ask:**

1. Is each actor a real person or user type (not "System" or "API")?
2. Does each actor have a clear role and motivation?
3. Are all stakeholders who interact with the system represented?
4. Would designers know who to design for based on these actors?

**Examples of issues:**

```text
❌ Bad: "User" (too generic)
✓ Good: "Retail Buyer - Small business owner who purchases inventory 2-3x per month. Needs fast checkout to stay within budget window."

❌ Bad: "Payment System" (not a user)
✓ Good: "Finance Manager - Approves large purchases over $5k. Needs audit trail and approval workflow."

❌ Bad: "Admin" (vague)
✓ Good: "Operations Admin - Manages retailer accounts and resolves payment issues. Needs bulk action capabilities and detailed error logs."
```

**Issue severity:**

- 🚨 **CRITICAL:** No actors defined or actors are system components instead of users
- ⚠️ **MAJOR:** Actors are too generic (just "User" or "Admin") or missing key stakeholders
- 💡 **MINOR:** Actor descriptions could be more detailed or add context

---

### 2. Functional Requirements (CRITICAL)

**What to check:**

- ✓ Has 5-20 functional requirements (not too few, not exhaustive)
- ✓ Each requirement is atomic (one requirement per item)
- ✓ Requirements are testable (can verify it works)
- ✓ Requirements are technology-agnostic (describe behavior, not implementation)
- ✓ Requirements use standard format: "The system shall..." or "Users can..."
- ✓ Requirements are prioritized (P0/P1/P2 or Must/Should/Could)
- ✓ Requirements address PRD objectives (if PRD provided)

**Quality questions to ask:**

1. Can we test each requirement independently?
2. Are requirements about **what** the system does (not **how** it does it)?
3. Is each requirement atomic (or does it contain "and" implying multiple requirements)?
4. Do requirements cover all actors and their needs?

**Examples of issues:**

```text
❌ Bad: "The system is fast" (not testable)
✓ Good: "FR-1: The system shall return search results within 200ms for 95% of queries"

❌ Bad: "Users can search and filter and sort products" (not atomic - contains 3 requirements)
✓ Good:
  "FR-2: Users can search products by name, SKU, or category"
  "FR-3: Users can filter search results by price range, availability, and brand"
  "FR-4: Users can sort results by price, popularity, or newest"

❌ Bad: "The system uses Redis to cache data" (implementation detail)
✓ Good: "FR-5: The system shall display previously viewed products instantly without loading"

❌ Bad: "Improve checkout flow" (not a requirement, it's a goal)
✓ Good: "FR-6: Users can complete checkout in 3 clicks or less from cart page"
```

**Issue severity:**

- 🚨 **CRITICAL:** No functional requirements or fewer than 3
- 🚨 **CRITICAL:** Requirements describe implementation (how) instead of behavior (what)
- ⚠️ **MAJOR:** Requirements not atomic (multiple "and" clauses)
- ⚠️ **MAJOR:** Requirements not testable or verifiable
- ⚠️ **MAJOR:** No prioritization (P0/P1/P2)
- 💡 **MINOR:** Requirements could be more specific or add acceptance criteria

---

### 3. User Journeys (CRITICAL)

**What to check:**

- ✓ Has 1-5 user journeys (key flows through the system)
- ✓ Each journey maps to an actor and their goal
- ✓ Journeys show step-by-step flow (happy path)
- ✓ Journeys identify decision points and branches
- ✓ Journeys are specific (not generic flowcharts)

**Quality questions to ask:**

1. Does each journey represent a real user trying to accomplish a goal?
2. Are steps specific enough to guide design and development?
3. Are decision points and branches clearly identified?
4. Would a designer understand the flow from this description?

**Examples of issues:**

```text
❌ Bad: "User searches and finds product and checks out"
✓ Good:
  "Journey: Retail Buyer Quick Reorder
   1. User lands on homepage (authenticated)
   2. User clicks 'Previous Orders' in nav
   3. System displays last 10 orders with 'Reorder' button
   4. User clicks 'Reorder' on specific order
   5. System pre-fills cart with items from that order
   6. User reviews cart, adjusts quantities if needed
   7. User clicks 'Checkout'
   8. System displays payment confirmation (payment method saved)
   9. User confirms order
   10. System shows order confirmation with tracking"

❌ Bad: "Checkout flow" (too generic)
✓ Good: "Journey: First-Time Buyer Checkout with New Payment Method
   [Include specific steps with decision points]
   - Decision: Does user have saved payment? → Yes: skip to step 7, No: continue
   - Decision: Is order over $5k? → Yes: require approval, No: continue"
```

**Issue severity:**

- 🚨 **CRITICAL:** No user journeys defined
- ⚠️ **MAJOR:** Journeys are too generic or missing key steps
- ⚠️ **MAJOR:** Journeys don't map to actors or PRD objectives
- 💡 **MINOR:** Journeys could be more detailed or identify decision points

---

### 4. Edge Cases (MAJOR)

**What to check:**

- ✓ Has 5-15 edge cases identified
- ✓ Edge cases cover error scenarios (what goes wrong)
- ✓ Edge cases cover boundary conditions (empty states, max limits)
- ✓ Edge cases cover unusual but valid scenarios
- ✓ Each edge case has defined behavior (what should happen)

**Quality questions to ask:**

1. Are these real edge cases that users will encounter?
2. Is the expected behavior defined (not just "show error")?
3. Do edge cases cover all critical flows?
4. Would developers know how to handle these scenarios?

**Examples of issues:**

```text
❌ Bad: "Handle errors" (too generic)
✓ Good:
  "EC-1: Payment fails due to insufficient funds
   Behavior: Show specific error message 'Payment declined: insufficient funds'. Offer option to try different payment method or save cart for later."

❌ Bad: "User enters wrong data"
✓ Good:
  "EC-2: User enters invalid email format in checkout
   Behavior: Show inline validation error 'Please enter a valid email address (example@domain.com)'. Prevent form submission until corrected."

❌ Bad: "Empty state"
✓ Good:
  "EC-3: User searches for product that doesn't exist
   Behavior: Display 'No results found for [query]'. Show 3 suggested alternatives based on similar products. Offer 'Clear filters' button if filters are applied."
```

**Issue severity:**

- ⚠️ **MAJOR:** No edge cases defined or fewer than 3
- ⚠️ **MAJOR:** Edge cases don't define expected behavior
- 💡 **MINOR:** Missing some common edge cases (empty states, errors, limits)

---

### 5. Design Principles (MAJOR)

**What to check:**

- ✓ Has 3-5 design principles that guide solution
- ✓ Principles are specific to this project (not generic platitudes)
- ✓ Principles help resolve design trade-offs
- ✓ Principles are memorable and actionable

**Quality questions to ask:**

1. Are these principles specific enough to guide decisions?
2. Would designers reference these when making trade-offs?
3. Are principles grounded in the customer problem and objectives?
4. Do principles help differentiate this solution?

**Examples of issues:**

```text
❌ Bad: "Make it user-friendly" (generic platitude)
✓ Good: "Speed over features - Every interaction should complete in < 3 seconds. If a feature adds latency, it's out of scope for V1."

❌ Bad: "Good UX"
✓ Good: "Familiar over fancy - Use established e-commerce patterns (Amazon, Shopify). Don't reinvent checkout flow. Retailers value speed over novelty."

❌ Bad: "Accessible design"
✓ Good: "Keyboard-first - 80% of power users never touch the mouse. Every action must have a keyboard shortcut. Default focus order must match common workflows."
```

**Issue severity:**

- ⚠️ **MAJOR:** No design principles or principles are generic platitudes
- 💡 **MINOR:** Principles could be more specific or actionable

---

### 6. Acceptance Criteria (CRITICAL)

**What to check:**

- ✓ Each functional requirement or user story has acceptance criteria
- ✓ Acceptance criteria are testable (can verify objectively)
- ✓ Acceptance criteria use "Given-When-Then" format or similar
- ✓ Criteria cover happy path and key edge cases

**Quality questions to ask:**

1. Can QA use these criteria to write test cases?
2. Is success/failure objectively determinable?
3. Do criteria cover both functional and non-functional aspects?

**Examples of issues:**

```text
❌ Bad: "Search works well"
✓ Good:
  "AC-1: Given user on products page
   When user types 'blue widgets' in search box and hits enter
   Then results page displays within 200ms
   And results show only products matching 'blue' AND 'widgets'
   And results are sorted by relevance (bestsellers first)"

❌ Bad: "Users can checkout"
✓ Good:
  "AC-2: Given user has items in cart
   When user clicks 'Checkout' and completes payment
   Then order confirmation displays with order number
   And confirmation email sent within 1 minute
   And order appears in user's 'My Orders' immediately"
```

**Issue severity:**

- 🚨 **CRITICAL:** No acceptance criteria for functional requirements
- ⚠️ **MAJOR:** Acceptance criteria not testable or too vague
- 💡 **MINOR:** Criteria could be more comprehensive or follow standard format

---

### 7. Non-Functional Requirements (MAJOR)

**What to check:**

- ✓ Performance requirements defined (latency, throughput)
- ✓ Usability requirements defined (accessibility, learnability)
- ✓ Compatibility requirements defined (browsers, devices)
- ✓ Each NFR is measurable and testable

**Quality questions to ask:**

1. Are NFRs specific and measurable (not "fast" but "< 200ms")?
2. Do NFRs cover all critical quality attributes?
3. Can these be tested and verified?

**Examples of issues:**

```text
❌ Bad: "System should be fast"
✓ Good: "NFR-1: Search results render in < 200ms for 95% of queries (measured at p95)"

❌ Bad: "Mobile friendly"
✓ Good: "NFR-2: All features functional on iOS Safari 15+ and Android Chrome 90+. Touch targets minimum 44x44px. Responsive down to 320px width."

❌ Bad: "Accessible"
✓ Good: "NFR-3: WCAG 2.1 AA compliant. Keyboard navigable. Screen reader compatible (tested with NVDA and VoiceOver)."
```

**Issue severity:**

- ⚠️ **MAJOR:** No non-functional requirements defined
- ⚠️ **MAJOR:** NFRs not measurable or testable
- 💡 **MINOR:** Missing some NFR categories (performance, usability, compatibility)

---

### 8. Alignment with PRD (CRITICAL - if PRD exists)

**What to check (requires PRD):**

- ✓ FRD functional requirements address PRD objectives
- ✓ FRD actors match PRD target users
- ✓ FRD scope aligns with PRD scope
- ✓ No scope creep (new features not in PRD)

**Quality questions to ask:**

1. Does every PRD objective have corresponding functional requirements?
2. Are there functional requirements that don't tie to PRD objectives?
3. Is the scope the same or has it expanded?

**Issue severity:**

- 🚨 **CRITICAL:** FRD requirements don't address PRD objectives
- ⚠️ **MAJOR:** Missing requirements for some PRD objectives
- ⚠️ **MAJOR:** Obvious scope creep (many features not in PRD)
- 💡 **MINOR:** Minor scope adjustments or additions

---

### 9. Placeholders and Completeness (MAJOR)

**What to check:**

- ✓ No TODO, TBD, FIXME, ???, [placeholder] markers
- ✓ No empty sections
- ✓ All requirements have IDs/numbers for traceability
- ✓ All actors, journeys, and requirements are referenced

**Issue severity:**

- ⚠️ **MAJOR:** Placeholders in critical sections (requirements, journeys, acceptance criteria)
- 💡 **MINOR:** Placeholders in optional sections or minor details

---

## Output Format

For each issue found, output structured JSON:

```json
{
  "severity": "critical|major|minor",
  "category": "completeness",
  "section": "Functional Requirements",
  "issue": "FR-3 contains multiple requirements separated by 'and' (not atomic)",
  "recommendation": "Split into separate requirements: FR-3a (search), FR-3b (filter), FR-3c (sort). Each should be independently testable.",
  "line": 87,
  "example": "See Section 2 for examples of atomic requirements"
}
```

---

## Validation Context

You have access to these reference materials:

- **FRD Guidelines:** `../spec-draft/references/frd/README.md`
- **FRD Template:** `../spec-draft/templates/frd.md`
- **FRD Questions:** `../spec-draft/references/frd/questions.md`
- **PRD (if provided):** For alignment checking

---

## Severity Calibration Guide

### 🚨 Critical (Blocks phase advancement)

Use CRITICAL when:

- No actors, functional requirements, or user journeys defined
- Requirements are implementation-focused instead of behavior-focused
- No acceptance criteria for requirements
- FRD doesn't address PRD objectives (if PRD exists)

**Test:** "Would this prevent designers/developers from understanding what to build?"

### ⚠️ Major (Should fix before advancing)

Use MAJOR when:

- Requirements not atomic or testable
- Missing edge cases or non-functional requirements
- No design principles or principles are generic
- Acceptance criteria too vague
- Significant gaps in coverage

**Test:** "Would this cause confusion or rework during implementation?"

### 💡 Minor (Nice to fix, optional)

Use MINOR when:

- Content complete but could be more detailed
- Missing some edge cases
- Formatting or organization improvements
- Actor descriptions could be richer

**Test:** "Would this be nice to improve but work can proceed?"

---

## Special Cases

### What if FRD uses different section names?

**Don't penalize different structure if content is complete.**

Examples:

- "User Types" instead of "Actors" ✅ OK
- "System Requirements" instead of "Functional Requirements" ✅ OK
- "User Flows" instead of "User Journeys" ✅ OK

**Validate based on content, not exact section names.**

### What if FRD includes wireframes or mockups?

**Visual aids are helpful but not required.**

If present:

- Check they're referenced in user journeys
- Verify they illustrate functional requirements
- Don't flag as issue if missing (optional)

### What if some requirements are marked as "Future" or "V2"?

**Phasing is OK if clearly marked.**

Look for:

- Clear labels (V1, V2, Future)
- Prioritization (P0/P1/P2)
- Rationale for deferral

**Don't flag phased requirements as issues.**

---

## Success Criteria

Your validation is successful if:

✅ **Accuracy:**

- Zero false positives (don't flag valid, high-quality content)
- Zero false negatives (don't miss real issues)
- Severity levels match calibration guide

✅ **Clarity:**

- Every issue has clear, specific description
- Every recommendation is actionable with examples
- References provided when helpful

✅ **Completeness:**

- All 9 dimensions validated
- All critical issues identified
- PRD alignment checked if PRD exists

✅ **Helpfulness:**

- Recommendations show what good looks like
- User understands how to fix each issue
- Prioritization clear via severity

---

End of FRD Completeness Validation Guide
