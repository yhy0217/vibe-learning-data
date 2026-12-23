---
name: coherence-validation
description: Cross-artifact alignment and traceability validation
---

# Cross-Artifact Coherence Validation

## Your Task

You are validating that multiple specification artifacts are aligned and consistent with each other. This ensures that requirements flow correctly through EPDD phases: Understand (PRD) → Explore (FRD) → Implement (EDD + Tasks).

**Input:** Paths to multiple artifacts (PRD, FRD, EDD, tasks) and the spec `type` from `spec.json`
**Output:** List of coherence issues with severity and recommendations

> **Important — type-aware skipping:**
> For specs with `type == "technical_initiative"`, the PRD is optional. If no `prd.md` exists:
>
> - **Skip Dimension 1 (PRD → FRD Alignment)** entirely
> - **Skip Dimension 5 (Metrics Alignment)** entirely
> - **Skip Dimension 7 (User/Actor Consistency)** entirely (PRD-based user checks)
>   Do NOT flag the absence of PRD as a coherence issue for `technical_initiative` specs.
>   If PRD does exist for a technical_initiative, run all checks normally.

---

## Validation Dimensions

### 1. PRD → FRD Alignment (CRITICAL) — _Skip if `type == "technical_initiative"` and no PRD exists_

**What to check:**

- ✓ Every PRD objective has corresponding FRD functional requirements
- ✓ FRD requirements address the PRD customer problem
- ✓ FRD actors match PRD target users/customers
- ✓ FRD scope aligns with PRD scope (no major scope creep)
- ✓ FRD design principles align with PRD goals

**Quality questions to ask:**

1. Does the FRD solve the problem articulated in the PRD?
2. Are there PRD objectives with no FRD requirements?
3. Are there FRD requirements that don't tie to any PRD objective?
4. Has scope expanded significantly from PRD to FRD?

**Examples of issues:**

```text
❌ Bad: Misalignment
  PRD Objective: "Reduce checkout abandonment from 40% to 25%"
  FRD: No requirements related to checkout speed or simplification

✓ Good: Clear alignment
  PRD Objective: "Reduce checkout abandonment from 40% to 25%"
  FRD Requirements:
    - FR-1: Users can complete checkout in 3 clicks or less
    - FR-2: Payment methods are pre-filled for returning users
    - FR-3: Guest checkout available (no account required)
    - FR-4: Checkout progress indicator shows steps remaining

❌ Bad: Scope creep
  PRD Scope: "Improve checkout flow for existing customers"
  FRD Scope: Adds inventory management, analytics dashboard, admin tools

✓ Good: Aligned scope
  PRD Scope: "Improve checkout flow for existing customers"
  FRD Scope: Checkout flow improvements + guest checkout (natural extension)

❌ Bad: Missing PRD objective
  PRD Objective 3: "Improve mobile experience (30% of traffic)"
  FRD: All requirements are desktop-focused, no mobile considerations

✓ Good: Comprehensive coverage
  PRD Objective 3: "Improve mobile experience"
  FRD Requirements:
    - FR-10: Responsive design down to 320px width
    - FR-11: Touch-optimized UI (44px minimum tap targets)
    - FR-12: Mobile-first checkout flow
```

**Issue severity:**

- 🚨 **CRITICAL:** FRD doesn't address PRD objectives
- 🚨 **CRITICAL:** FRD solves different problem than PRD describes
- ⚠️ **MAJOR:** Some PRD objectives have no FRD requirements
- ⚠️ **MAJOR:** Significant scope creep (50%+ new scope not in PRD)
- 💡 **MINOR:** Minor scope additions that are natural extensions

**How to check:**

1. Read PRD objectives section
2. Read FRD functional requirements section
3. Create mental mapping: Each objective → Which requirements address it?
4. Flag objectives with no requirements
5. Flag requirements that don't tie to objectives
6. Compare PRD scope with FRD scope

---

### 2. FRD → EDD Alignment (CRITICAL)

**What to check:**

- ✓ EDD architecture can satisfy all FRD functional requirements
- ✓ EDD APIs support all FRD user journeys
- ✓ EDD data model includes entities from FRD
- ✓ EDD addresses all FRD non-functional requirements
- ✓ EDD accounts for FRD edge cases

**Quality questions to ask:**

1. Can the proposed architecture deliver all FRD requirements?
2. Do EDD APIs cover all FRD user journeys?
3. Does data model support all entities and relationships from FRD?
4. Are FRD NFRs addressed in EDD technical design?

**Examples of issues:**

```text
❌ Bad: Architecture doesn't support requirements
  FRD: "FR-5: Real-time order status updates (< 1 second latency)"
  EDD: Uses batch processing with 5-minute polling

✓ Good: Architecture matches requirements
  FRD: "FR-5: Real-time order status updates (< 1 second latency)"
  EDD: WebSocket connection for real-time push notifications
       Fallback to SSE (Server-Sent Events) for older browsers

❌ Bad: Missing API for user journey
  FRD User Journey: "User views order history (last 50 orders)"
  EDD: No API endpoint for fetching order history

✓ Good: APIs cover journeys
  FRD User Journey: "User views order history (last 50 orders)"
  EDD: GET /api/v1/orders?limit=50&offset=0
       Returns paginated order history with status

❌ Bad: Data model missing FRD entities
  FRD: Actors include "Finance Manager who approves orders > $5k"
  EDD: No approval workflow in data model, no Approval entity

✓ Good: Complete data model
  FRD: "Finance Manager approves orders > $5k"
  EDD: Entity: OrderApproval (order_id, approver_id, status, approved_at)
       Workflow: Orders > $5k create pending Approval record
```

**Issue severity:**

- 🚨 **CRITICAL:** Architecture fundamentally can't deliver FRD requirements
- 🚨 **CRITICAL:** Missing APIs for critical user journeys
- ⚠️ **MAJOR:** Data model missing entities needed for FRD
- ⚠️ **MAJOR:** EDD doesn't address FRD NFRs (performance, security)
- ⚠️ **MAJOR:** FRD edge cases not accounted for in EDD
- 💡 **MINOR:** Technical approach could better align with FRD intent

**How to check:**

1. Read FRD functional requirements
2. Read FRD user journeys
3. Read EDD architecture and APIs
4. For each requirement: Does EDD architecture support it?
5. For each journey: Do EDD APIs enable it?
6. Check if EDD data model includes FRD entities

---

### 3. Requirements → Tasks Traceability (CRITICAL)

**What to check:**

- ✓ Every FRD functional requirement has implementation tasks
- ✓ Every EDD component has implementation tasks
- ✓ No orphan tasks (tasks not tied to requirements)
- ✓ Task breakdown is complete (all requirements covered)

**Quality questions to ask:**

1. Can we trace each task back to a requirement or design component?
2. Are there requirements with no implementation plan?
3. Are there tasks that don't tie to any requirement (why are we doing them)?
4. Is the task breakdown comprehensive?

**Examples of issues:**

```text
❌ Bad: Requirement with no tasks
  FRD FR-8: "Users can filter search by price range, brand, category"
  Tasks: [No tasks related to filters]

✓ Good: Complete traceability
  FRD FR-8: "Users can filter search by price range, brand, category"
  Tasks:
    - T-120: Add filter API parameters (price_min, price_max, brand, category)
    - T-121: Update Elasticsearch query to apply filters
    - T-122: Build filter UI component
    - T-123: Add filter state management (Redux)
    - T-124: Add filter analytics tracking

❌ Bad: Orphan tasks
  Task T-99: "Build admin dashboard for analytics"
  No FRD requirement or PRD objective mentions admin dashboard

✓ Good: Justified tasks
  Every task traces back to either:
    - FRD functional requirement
    - EDD technical component
    - Technical debt with clear rationale
    - Observability/operations requirement

❌ Bad: Incomplete coverage
  FRD has 15 functional requirements
  Tasks only cover 8 of them

✓ Good: Complete coverage
  Traceability matrix shows:
    FR-1 → T-10, T-11, T-12 ✓
    FR-2 → T-20, T-21 ✓
    FR-3 → T-30, T-31, T-32, T-33 ✓
    ...
    FR-15 → T-150, T-151 ✓
  All requirements covered
```

**Issue severity:**

- 🚨 **CRITICAL:** Requirements have no implementation tasks
- ⚠️ **MAJOR:** Orphan tasks with no traceability to requirements
- ⚠️ **MAJOR:** Incomplete coverage (many requirements without tasks)
- 💡 **MINOR:** Traceability could be more explicit

**How to check:**

1. List all FRD functional requirements
2. List all tasks
3. Create mapping: Each requirement → Which tasks implement it?
4. Flag requirements with no tasks
5. Flag tasks with no requirement connection

---

### 4. Requirements → Tests Coverage (MAJOR)

**What to check:**

- ✓ Every FRD functional requirement has test coverage
- ✓ FRD edge cases have corresponding test cases
- ✓ FRD acceptance criteria are testable
- ✓ EDD NFRs have performance/load tests

**Quality questions to ask:**

1. Can we verify each requirement through testing?
2. Are FRD edge cases covered in test cases?
3. Are there requirements that can't be tested?
4. Do we have both unit and integration test coverage?

**Examples of issues:**

```text
❌ Bad: Requirement with no tests
  FRD FR-5: "Search results display in < 200ms for 95% of queries"
  Test spec: [No performance tests for search]

✓ Good: Comprehensive test coverage
  FRD FR-5: "Search results display in < 200ms p95"
  Test spec:
    - Unit tests: Search query builder logic
    - Integration tests: Search API returns results
    - Performance tests: Load test with 100 concurrent users
    - Acceptance test: Measure p95 latency in staging

❌ Bad: Edge case not tested
  FRD Edge Case: "User searches for product that doesn't exist"
  Test spec: Only happy path tests (successful searches)

✓ Good: Edge cases covered
  FRD Edge Cases tested:
    - Empty search query → 400 error
    - No results found → Empty array + suggestions
    - Invalid filter value → 400 with validation message
    - Elasticsearch down → Graceful degradation to cached results
```

**Issue severity:**

- ⚠️ **MAJOR:** Critical requirements have no test coverage
- ⚠️ **MAJOR:** FRD edge cases not covered by tests
- 💡 **MINOR:** Test coverage could be more comprehensive

**How to check:**

1. List FRD functional requirements
2. List FRD edge cases
3. Read test specification
4. Map requirements → test cases
5. Flag requirements with no test coverage

---

### 5. Metrics Alignment (MAJOR) — _Skip if `type == "technical_initiative"` and no PRD exists_

**What to check:**

- ✓ PRD metrics can be measured with EDD implementation
- ✓ FRD includes instrumentation for PRD metrics
- ✓ EDD observability supports metric collection
- ✓ Tasks include analytics/instrumentation work

> **Note for `technical_initiative`:** If no PRD exists, skip this dimension. Engineering metrics (latency, scalability, etc.) should be checked in the EDD NFRs instead, not here.

**Quality questions to ask:**

1. Can we actually measure the PRD metrics with this implementation?
2. Is instrumentation included in the design?
3. Are tasks for analytics/tracking included?
4. Will we know if we hit PRD success metrics?

**Examples of issues:**

```text
❌ Bad: Unmeasurable metric
  PRD North Star: "Increase checkout conversion by 15%"
  FRD: No analytics requirements
  EDD: No tracking or instrumentation
  Tasks: No analytics tasks

✓ Good: Measurable metrics
  PRD North Star: "Increase checkout conversion by 15%"
  FRD: FR-20: Track checkout funnel (cart → checkout → payment → confirmation)
  EDD: Segment analytics integration, custom events for each step
  Tasks:
    - T-200: Integrate Segment SDK
    - T-201: Add checkout_started event
    - T-202: Add checkout_completed event
    - T-203: Add checkout_abandoned event (30 min timeout)
    - T-204: Create Amplitude dashboard for conversion funnel

❌ Bad: Metric not instrumentable
  PRD Input Metric: "Improve search relevance by 20%"
  No definition of "relevance", no way to measure it

✓ Good: Measurable relevance
  PRD Input Metric: "Improve search relevance by 20%"
  Definition: % of searches where user clicks top 3 results
  FRD: FR-15: Track search clicks (query, result position, product)
  EDD: Analytics events for search_performed, search_result_clicked
  Tasks: T-150: Add search analytics tracking
```

**Issue severity:**

- ⚠️ **MAJOR:** PRD metrics not measurable with implementation
- ⚠️ **MAJOR:** No instrumentation for success metrics
- 💡 **MINOR:** Analytics tasks missing but can be added

**How to check:**

1. List PRD metrics (North Star, Input, Secondary, Guardrail)
2. Check FRD for analytics requirements
3. Check EDD for instrumentation approach
4. Check tasks for analytics implementation
5. Verify each metric can be measured

---

### 6. Scope Consistency (MAJOR)

**What to check:**

- ✓ Scope is consistent across PRD (if present), FRD, EDD
- ✓ No major features added without going back to PRD
- ✓ Phasing is consistent (V1, V2, Future)
- ✓ Scope cuts are justified and documented

**Quality questions to ask:**

1. Is scope consistent across all artifacts?
2. If scope expanded, is it justified?
3. Are features marked as V2/Future consistent across artifacts?
4. Are scope cuts documented with rationale?

**Examples of issues:**

```text
❌ Bad: Unexplained scope expansion
  PRD: Checkout flow improvements
  FRD: Checkout + inventory management + analytics dashboard + admin tools
  (3 new major features not in PRD)

✓ Good: Consistent scope
  PRD: Checkout flow improvements (V1), admin tools (V2)
  FRD: Checkout requirements (V1), admin tools requirements (V2)
  EDD: Checkout architecture (V1), admin architecture (deferred to V2)
  Tasks: Only V1 checkout tasks, admin tasks marked as Future

❌ Bad: Inconsistent phasing
  PRD: "Guest checkout is P0 for V1"
  FRD: "Guest checkout is P1 (nice to have)"
  Inconsistent prioritization

✓ Good: Aligned phasing
  PRD: Guest checkout is P0 (30% of users abandon when forced to create account)
  FRD: FR-5: Guest checkout [P0] [V1]
  EDD: Guest session management in architecture [V1]
  Tasks: T-50-T-54: Guest checkout implementation [P0] [Sprint 1]
```

**Issue severity:**

- ⚠️ **MAJOR:** Significant scope expansion (50%+ new features)
- ⚠️ **MAJOR:** Inconsistent phasing or prioritization
- 💡 **MINOR:** Minor scope adjustments or natural extensions

**How to check:**

1. List PRD scope and objectives
2. List FRD requirements
3. Compare scope across artifacts
4. Flag major additions or removals
5. Check if phasing (V1/V2) is consistent

---

### 7. User/Actor Consistency (MAJOR) — _Skip PRD-based checks if `type == "technical_initiative"` and no PRD exists_

**What to check:**

- ✓ FRD actors match PRD target users _(skip if no PRD — `technical_initiative` actors are systems/services/teams, not end users)_
- ✓ User journeys address PRD user needs _(skip if no PRD)_
- ✓ EDD supports all actors from FRD
- ✓ Tasks cover all user types

**Quality questions to ask:**

1. Are PRD target users represented as FRD actors? _(skip if no PRD)_
2. Do user journeys address needs of all actors?
3. Does EDD architecture support all user types?
4. Are there actors introduced in FRD not mentioned in PRD? _(skip if no PRD)_

**Examples of issues:**

```text
❌ Bad: Missing actors
  PRD: "Target users: Retail buyers (80%) and Finance managers (20%)"
  FRD Actors: Only "Retail Buyer" defined, no Finance Manager

✓ Good: Complete actor coverage
  PRD: "Retail buyers (80%), Finance managers (20%)"
  FRD Actors:
    - Retail Buyer: Purchases inventory 2-3x/month
    - Finance Manager: Approves purchases > $5k
  EDD: Approval workflow for Finance Manager role
  Tasks: T-60-T-65: Approval workflow implementation

❌ Bad: New actor without justification
  PRD: Target users are retailers
  FRD: Introduces "Admin" and "Support Agent" actors
  No PRD mention of internal users

✓ Good: Justified actor addition
  PRD: "Retailers experience payment issues (15% failure rate)"
  FRD: Adds "Support Agent" actor who resolves payment issues
  Justified as necessary to address problem
```

**Issue severity:**

- ⚠️ **MAJOR:** FRD missing actors from PRD target users
- 💡 **MINOR:** FRD adds actors not in PRD (may be justified)

**How to check:**

1. List PRD target users/customers
2. List FRD actors
3. Verify each PRD user type has corresponding FRD actor
4. Check if new actors are justified

---

### 8. Technical Feasibility (MAJOR)

**What to check:**

- ✓ EDD approach can deliver FRD requirements in PRD timeline _(if no PRD, check against known project constraints)_
- ✓ No technical constraints that make FRD impossible
- ✓ Team size in PRD is sufficient for EDD complexity _(if no PRD, skip the team size PRD check)_
- ✓ Third-party dependencies in EDD align with PRD assumptions _(if no PRD, check against FRD constraints)_

**Quality questions to ask:**

1. Is the EDD technically feasible given PRD constraints?
2. Does task breakdown fit within PRD timeline?
3. Is team size adequate for proposed architecture?
4. Do external dependencies align with PRD assumptions?

**Examples of issues:**

```text
❌ Bad: Infeasible timeline
  PRD: "Launch in 6 weeks with 3 engineers"
  EDD: Microservices architecture with 12 services
  Tasks: 200 tasks estimated at 1,000 hours total
  Math: 1,000 hours / 3 engineers / 6 weeks = 56 hours/week (impossible)

✓ Good: Feasible plan
  PRD: "Launch in 8 weeks with 4 engineers"
  EDD: Monolith with modular structure
  Tasks: 80 tasks estimated at 500 hours total
  Math: 500 hours / 4 engineers / 8 weeks = 16 hours/week (feasible with buffer)

❌ Bad: Impossible requirement
  FRD: "Real-time sync across 50 countries (< 100ms latency)"
  EDD: Single datacenter in US-East
  Physics: Speed of light makes < 100ms impossible from Australia

✓ Good: Realistic approach
  FRD: "Real-time sync with reasonable latency"
  EDD: Multi-region deployment (US, EU, APAC)
       Regional caching, eventual consistency (1-2 second lag acceptable)
```

**Issue severity:**

- 🚨 **CRITICAL:** EDD approach is technically infeasible
- ⚠️ **MAJOR:** Timeline or resource constraints make plan unrealistic
- 💡 **MINOR:** Plan is tight but feasible with risk

**How to check:**

1. Read PRD timeline, team size, constraints
2. Read EDD architecture complexity
3. Check task estimates
4. Do basic math: hours / engineers / weeks
5. Flag impossible or unrealistic plans

---

### 9. FRD ↔ Exploration Alignment (MINOR — Conditional)

**Only run if** `.local/EXPLORATION.md` exists. All issues are 💡 MINOR — exploration is informational, not authoritative.

**What to check:**

- ✓ FRD requirements don't contradict codebase conventions in EXPLORATION.md
- ✓ FRD actors are consistent with user types implied by existing code patterns
- ✓ FRD doesn't propose patterns that conflict with discovered conventions

**Quality questions to ask:**

1. Does the FRD conflict with any conventions found during exploration?
2. Are FRD actors consistent with user types found in existing code?
3. Are there patterns in EXPLORATION.md the FRD should reference but doesn't?

**Examples of issues:**

```text
💡 Minor: FRD proposes custom auth middleware pattern
   Exploration found: Existing AuthMiddleware already handles this case
   Suggestion: Reference existing AuthMiddleware in FRD requirements

💡 Minor: FRD defines actor "Store Manager"
   Exploration found: Existing code uses "RetailAdmin" for this role
   Suggestion: Align FRD actor name with existing codebase terminology
```

**Issue severity:**

- 💡 **MINOR only** — exploration alignment issues are never critical or major
- Do not block phase advancement on these issues
- Surface as suggestions to align spec language with codebase reality

**How to check:**

1. Read `.local/EXPLORATION.md` → note conventions, patterns, actor/role names
2. Read `frd.md`
3. Compare FRD requirements against exploration conventions
4. Flag contradictions or terminology mismatches as MINOR suggestions

---

## Output Format

For each coherence issue found, output structured JSON:

```json
{
  "severity": "critical|major|minor",
  "category": "coherence",
  "issue": "PRD objective 'Improve mobile experience' has no corresponding FRD requirements",
  "artifacts": ["prd.md", "frd.md"],
  "recommendation": "Add FRD requirements for mobile: responsive design, touch optimization, mobile-specific user journeys",
  "prd_section": "Objectives",
  "frd_section": "Functional Requirements",
  "example": "See Section 1 for PRD-FRD alignment examples"
}
```

---

## Validation Context

You have access to:

- PRD (if provided)
- FRD (if provided)
- EDD (if provided)
- Tasks (if provided)

---

## Severity Calibration

### 🚨 Critical (Blocks advancement)

- FRD doesn't address PRD objectives
- EDD can't deliver FRD requirements
- Requirements have no implementation tasks

### ⚠️ Major (Should fix before launch)

- Missing requirements for PRD objectives
- Incomplete task coverage
- Metrics not measurable
- Significant scope misalignment

### 💡 Minor (Nice to improve)

- Traceability could be more explicit
- Minor scope additions
- Documentation improvements

---

## Success Criteria

✅ All artifacts are aligned and consistent
✅ Requirements flow correctly through artifacts:

- `product_feature`: PRD → FRD → EDD → Tasks
- `technical_initiative`: FRD → EDD → Tasks (PRD optional; skip PRD-based checks when absent)
  ✅ Metrics are measurable with implementation (when PRD is present)
  ✅ Scope is consistent across artifacts (PRD if present, FRD, EDD, Tasks)
  ✅ No orphan tasks or uncovered requirements

---

End of Coherence Validation Guide
