---
name: tasks-completeness
artifact: tasks
description: Semantic validation for task breakdown completeness and quality
---

# Tasks Completeness Validation

## Structural Validation Runs First

If `tasks.md` exists in the spec directory, **structural validation runs before this semantic check** via `validate_tasks.py`. Structural validation covers:

- Required front-matter fields (`spec_id`, `feature`, `phase_count`)
- At least one Phase section with at least one Group
- Referential integrity (`Depends on` IDs all exist)
- Cycle detection (no circular dependencies)
- Task-level `Priority` field present (`P0`/`P1`/`P2`)
- Task-level `Implements FRD` present and non-empty
- Task-level code pointers present with CREATE/MODIFY + PATTERN + TEST per task
- Group/task `Implements FRD` cross-check (task FRDs ⊆ group FRDs)
- FRD traceability (at least one FR-XXX per group `**Implements:**`)
- Summary count consistency
- Acceptance criteria format (AC1: GIVEN/WHEN/THEN)
- Task ID format `sdd.p{phase}.{group}.{n}` (enforced by `validate_tasks.py`; rejects Linear-style `TEAM-N`, legacy `P1.BE.1`, and hyphenated `sdd-p1-be-1` IDs)

Run it directly:

```text
python3 plugins/sdd/skills/spec-draft/scripts/validate_tasks.py tasks.md [--frd frd.md]
```

**This semantic validation (below) handles qualitative checks** that automated parsing cannot: AC quality, task sizing, error handling coverage, and traceability depth.

---

## Your Task

You are validating a task breakdown document against Faire's EPDD standards. The task breakdown translates EDD design and FRD requirements into implementation-ready work items.

**Input:** Path to `tasks.md` (markdown is the sole artifact and source of truth)
**Output:** List of issues with severity, recommendations, and line numbers

---

## Validation Dimensions

### 1. Task Organization (CRITICAL)

**What to check:**

- ✓ Tasks are organized logically (by user story, epic, or feature)
- ✓ Clear hierarchy (epics → stories → tasks, or similar)
- ✓ Not flat list of random tasks
- ✓ Organization makes dependencies clear

**Quality questions to ask:**

1. Is it clear which tasks belong to which feature/story?
2. Would a developer know where to start?
3. Is the organization consistent throughout?
4. Does organization reveal the implementation order?

**Examples of issues:**

```text
❌ Bad: Flat list of 50 tasks
  "Task 1: Write API endpoint
   Task 2: Update database
   Task 3: Fix CSS bug
   Task 4: Add validation
   ..."

✓ Good: Organized by user story
  "Epic 1: Checkout Flow

   User Story 1.1: Quick Reorder
   As a retail buyer, I want to reorder from previous orders

   Tasks:
   - T-1.1.1: Add 'Previous Orders' API endpoint
   - T-1.1.2: Create 'Reorder' button component
   - T-1.1.3: Implement cart pre-fill logic
   - T-1.1.4: Add analytics tracking for reorders

   User Story 1.2: Guest Checkout
   As a new user, I want to checkout without creating account

   Tasks:
   - T-1.2.1: Add guest session management
   - T-1.2.2: Update checkout API to support guests
   - T-1.2.3: Add email collection in checkout flow"

✓ Also Good: Organized by technical layer
  "Phase 1: Data Layer
   - Task 1: Create database schema
   - Task 2: Add migrations
   - Task 3: Create data access layer

   Phase 2: API Layer (depends on Phase 1)
   - Task 4: Implement REST endpoints
   - Task 5: Add request validation
   - Task 6: Add error handling"
```

**Issue severity:**

- 🚨 **CRITICAL:** Tasks are unorganized flat list
- 🚨 **CRITICAL:** No clear grouping or structure
- ⚠️ **MAJOR:** Organization exists but inconsistent or unclear
- 💡 **MINOR:** Organization could be improved for clarity

---

### 2. Task Clarity and Atomicity (CRITICAL)

**What to check:**

- ✓ Each task is clearly described (what needs to be done)
- ✓ Tasks are atomic (one task, one deliverable)
- ✓ Tasks are right-sized (3-8 hours, not 1 hour or 3 days)
- ✓ Tasks are implementable (not placeholders like "build feature X")

**Quality questions to ask:**

1. Could a developer start working on this task without clarification?
2. Is the task small enough to complete in a day or two?
3. Is the task atomic (or does it say "and" implying multiple tasks)?
4. Is the deliverable clear (what "done" looks like)?

**Examples of issues:**

```text
❌ Bad: "Build search feature" (not atomic, too vague)
✓ Good:
  "T-101: Implement search API endpoint
   - Create GET /api/v1/search endpoint
   - Accept query parameter 'q' and optional filters
   - Return products matching query from Elasticsearch
   - Handle errors (400 for invalid query, 500 for ES down)"

❌ Bad: "Fix bugs and add tests" (multiple tasks)
✓ Good:
  "T-102: Add request validation with failing test first
   - Write failing unit test for invalid checkout requests
   - Add minimal validation logic to make the test pass
   - Cover edge cases (empty cart, invalid payment method) in the same task"

❌ Bad: "Implement payment processing" (too large)
✓ Good - Split into smaller tasks:
  "T-103: Integrate Stripe SDK
   T-104: Create payment intent on checkout
   T-105: Handle payment success webhook
   T-106: Handle payment failure and retry logic
   T-107: Add payment status to order model"

❌ Bad: "Update code" (vague)
✓ Good:
  "T-108: Refactor product search to use Elasticsearch
   - Replace SQL query with ES query DSL
   - Update tests to mock ES instead of DB
   - Maintain backward compatible API response"
```

**Issue severity:**

- 🚨 **CRITICAL:** Tasks are vague placeholders ("TODO: implement feature")
- ⚠️ **MAJOR:** Tasks not atomic (contain multiple deliverables)
- ⚠️ **MAJOR:** Tasks too large (multiple days of work)
- ⚠️ **MAJOR:** Tasks too small (trivial, should be combined)
- 💡 **MINOR:** Task descriptions could be more specific

---

### 3. Acceptance Criteria (CRITICAL)

**What to check:**

- ✓ Each task has acceptance criteria
- ✓ Each criterion is prefixed with `AC{N}:` (e.g., `AC1:`, `AC2:`)
- ✓ Each criterion uses Gherkin format: `GIVEN {precondition} WHEN {action} THEN {expected outcome}`
- ✓ Criteria are testable (can verify objectively)
- ✓ Criteria define "done" clearly
- ✓ Criteria cover functional and edge cases

**Quality questions to ask:**

1. How will we know if this task is complete?
2. Does each criterion have `AC{N}:` prefix for cross-referencing?
3. Does each criterion follow `GIVEN/WHEN/THEN` structure?
4. Do criteria cover happy path and error cases?
5. Would QA know what to test from these criteria?

**Examples of issues:**

```text
❌ Bad: "Task complete when code works"
❌ Bad (no IDs, no Gherkin):
  "Acceptance criteria:
   - API returns products
   - Returns 400 on bad input"

✓ Good:
  "Task sdd.p1.be.1: Search API endpoint

   Acceptance criteria:
   - AC1: GIVEN a valid query WHEN GET /api/v1/search?q=widgets is called THEN response includes matching products with id, name, price, image_url
   - AC2: GIVEN a query with no results WHEN GET /api/v1/search?q=zzz is called THEN response returns empty array []
   - AC3: GIVEN missing query param WHEN GET /api/v1/search is called THEN response returns 400
   - AC4: GIVEN 100 concurrent requests WHEN search is called THEN p95 response time is under 200ms"

✓ Good (frontend):
  "Task sdd.p1.fe.1: Banner component

   Acceptance criteria:
   - AC1: GIVEN feature flag enabled and falseOosCount > 0 WHEN brand portal loads THEN false OOS banner is visible
   - AC2: GIVEN feature flag disabled WHEN brand portal loads THEN no banner is rendered"
```

**Issue severity:**

- 🚨 **CRITICAL:** No acceptance criteria for tasks
- ⚠️ **MAJOR:** Acceptance criteria missing `AC{N}:` prefix (not cross-referenceable)
- ⚠️ **MAJOR:** Acceptance criteria not in Gherkin format (missing GIVEN/WHEN/THEN)
- ⚠️ **MAJOR:** Criteria too vague or not testable
- 💡 **MINOR:** Criteria could be more comprehensive

---

### 4. Dependencies (CRITICAL)

**What to check:**

- ✓ Task dependencies are identified
- ✓ Dependencies are explicit (Task X depends on Task Y)
- ✓ Dependency order is implementable (no circular dependencies)
- ✓ Critical path is identifiable

**Quality questions to ask:**

1. Are all dependencies between tasks identified?
2. Is there a logical order to implement tasks?
3. Can we identify the critical path?
4. Are there circular dependencies (Task A depends on B, B depends on A)?

**Examples of issues:**

```text
❌ Bad: No dependencies mentioned
✓ Good:
  "Phase 1: Foundation
   T-101: Create database schema (no dependencies)
   T-102: Add database migrations (depends on T-101)
   T-103: Create data models (depends on T-102)

   Phase 2: API Layer (depends on Phase 1 complete)
   T-201: Implement search endpoint (depends on T-103)
   T-202: Add API authentication (depends on T-103)
   T-203: Implement checkout endpoint (depends on T-103, T-202)

   Phase 3: Frontend (depends on Phase 2 APIs)
   T-301: Build search UI (depends on T-201)
   T-302: Build checkout UI (depends on T-203)"

✓ Also Good: Dependency graph
  "Critical Path:
   T-101 → T-102 → T-103 → T-203 → T-302
   (Database → API Auth → Checkout API → Checkout UI)

   Parallel work:
   - T-201 (Search API) can happen in parallel with T-203
   - T-301 (Search UI) can happen after T-201, parallel with T-302"
```

**Issue severity:**

- 🚨 **CRITICAL:** No dependencies identified when tasks clearly depend on each other
- 🚨 **CRITICAL:** Circular dependencies present
- ⚠️ **MAJOR:** Dependencies incomplete or unclear
- 💡 **MINOR:** Critical path not identified but dependencies are clear

---

### 5. Traceability to Requirements (MAJOR)

**What to check (if FRD/PRD provided):**

- ✓ Each FRD functional requirement has corresponding tasks
- ✓ Each task traces back to a requirement or user story
- ✓ No orphan tasks (tasks that don't tie to requirements)
- ✓ Coverage is complete (all requirements have implementation tasks)

**Quality questions to ask:**

1. Can we trace each task back to a requirement?
2. Are there requirements with no implementation tasks?
3. Are there tasks that don't tie to any requirement?
4. Is the mapping between requirements and tasks clear?

**Examples of issues:**

```text
❌ Bad: No traceability
✓ Good:
  "Requirement FR-5: Users can search products by name, SKU, or category

   Implementation Tasks:
   - T-101: Add Elasticsearch indexing for products (supports FR-5)
   - T-102: Create search API with name/SKU/category filters (implements FR-5)
   - T-103: Build search UI component (implements FR-5)
   - T-104: Add search analytics tracking (supports FR-5)"

✓ Also Good: Traceability matrix
  "Requirement Coverage:
   FR-1: Quick reorder → T-50, T-51, T-52 ✓
   FR-2: Guest checkout → T-60, T-61, T-62 ✓
   FR-3: Payment retry → T-70, T-71 ✓
   FR-4: Order tracking → [NO TASKS] ❌ Missing
   FR-5: Product search → T-101, T-102, T-103, T-104 ✓"
```

**Issue severity:**

- ⚠️ **MAJOR:** Requirements have no implementation tasks
- ⚠️ **MAJOR:** Tasks don't trace back to requirements
- 💡 **MINOR:** Traceability could be more explicit

---

### 6. Estimates and Prioritization (MAJOR)

**What to check:**

- ✓ Tasks have effort estimates (hours, days, or story points)
- ✓ Tasks are prioritized (P0/P1/P2 or Must/Should/Could)
- ✓ Estimates are realistic (not all tasks "2 hours")
- ✓ Prioritization aligns with PRD objectives and FRD requirements

**Quality questions to ask:**

1. Do estimates seem realistic for the work described?
2. Is prioritization clear (what must be done vs nice-to-have)?
3. Does prioritization align with business priorities?
4. Can we identify MVP scope from prioritization?

**Examples of issues:**

```text
❌ Bad: No estimates or priorities
✓ Good:
  "Sprint 1: MVP (P0 tasks only)

   T-101: Database schema [P0] [4 hours]
   T-102: Database migrations [P0] [2 hours]
   T-103: Search API endpoint [P0] [6 hours]
   T-104: Basic search UI [P0] [8 hours]

   Sprint 2: Enhancements (P1 tasks)

   T-201: Advanced filters [P1] [5 hours]
   T-202: Search analytics [P1] [3 hours]
   T-203: Search suggestions [P1] [6 hours]

   Future: Nice-to-haves (P2 tasks)

   T-301: Saved searches [P2] [4 hours]
   T-302: Search export [P2] [3 hours]"

✓ Also Good: Story points with velocity
  "Team velocity: 40 story points per 2-week sprint

   Epic 1: Checkout (32 points) - Sprint 1
   T-101: [8 points] [P0] Guest checkout
   T-102: [5 points] [P0] Payment integration
   T-103: [13 points] [P0] Order processing
   T-104: [6 points] [P0] Email confirmation

   Epic 2: Search (28 points) - Sprint 2
   T-201: [8 points] [P0] Basic search
   T-202: [5 points] [P1] Filters
   ..."
```

**Issue severity:**

- ⚠️ **MAJOR:** No prioritization (can't identify MVP scope)
- 💡 **MINOR:** No estimates (helpful but not required)
- 💡 **MINOR:** Estimates seem unrealistic

---

### 7. Technical Details (MAJOR)

**What to check:**

- ✓ Tasks include enough technical detail to implement
- ✓ Technology choices are specified when relevant
- ✓ Testing approach is mentioned
- ✓ Migration/deployment considerations noted

**Quality questions to ask:**

1. Does task description include implementation hints?
2. Are technology choices clear (which library, which API)?
3. Is testing mentioned (unit tests, integration tests)?
4. Are deployment/migration concerns addressed?

**Examples of issues:**

```text
❌ Bad: "Implement search"
✓ Good:
  "T-101: Implement product search API

   Technical approach:
   - Use Elasticsearch client library (elasticsearch-js)
   - Query DSL: multi_match across name, sku, description fields
   - Boost name field (weight: 3x)
   - Pagination: 20 results per page, max 100
   - Response time budget: 200ms p95

   Testing:
   - Unit tests: Query building logic
   - Integration tests: ES query against test index
   - Performance tests: Load test with 100 concurrent users

   Deployment:
   - Requires ES index created (T-100)
   - No database migration needed
   - Feature flag: search_v2_enabled"

❌ Bad: "Add validation"
✓ Good:
  "T-102: Add request validation for checkout API

   Technical approach:
   - Use Joi validation library
   - Validate: items (array, min 1), payment_method_id (UUID)
   - Return 400 with validation errors in response

   Testing:
   - Unit tests: 10+ test cases covering edge cases
   - Test invalid inputs: empty cart, invalid UUID, missing fields

   Error response format:
   { 'error': 'Validation failed', 'details': { field: error } }"
```

**Issue severity:**

- ⚠️ **MAJOR:** Tasks lack technical detail (ambiguous how to implement)
- 💡 **MINOR:** Testing approach not mentioned
- 💡 **MINOR:** Technology choices could be more specific

---

### 8. Edge Cases and Error Handling (MAJOR)

**What to check:**

- ✓ Error handling tasks are identified
- ✓ Edge cases from FRD are translated to implementation tasks
- ✓ Failure modes are addressed
- ✓ Observability/logging tasks included

**Quality questions to ask:**

1. Are error scenarios addressed (not just happy path)?
2. Are FRD edge cases covered in tasks?
3. Is logging/monitoring included in tasks?
4. Are failure recovery tasks identified?

**Examples of issues:**

```text
❌ Bad: Only happy path tasks
✓ Good:
  "User Story: Payment Processing

   Happy path:
   T-101: Integrate Stripe payment intent API
   T-102: Update order status on payment success

   Error handling:
   T-103: Handle payment declined (insufficient funds)
   T-104: Handle payment timeout (show retry UI)
   T-105: Handle Stripe API failure (retry with exponential backoff)
   T-106: Add payment failure logging (CloudWatch)

   Edge cases:
   T-107: Handle duplicate payment attempts (idempotency key)
   T-108: Handle partial refunds (admin initiated)
   T-109: Handle currency mismatch (validate before submission)"

✓ Also Good: Observability tasks
  "Feature: Search

   Core implementation:
   T-101-T-105: [Search feature tasks]

   Observability:
   T-110: Add search latency metrics (p50, p95, p99)
   T-111: Add search error logging (ES failures)
   T-112: Add search analytics (queries, results, clicks)
   T-113: Create CloudWatch dashboard for search health
   T-114: Set up alerts (latency > 500ms, error rate > 1%)"
```

**Issue severity:**

- ⚠️ **MAJOR:** No error handling tasks
- ⚠️ **MAJOR:** FRD edge cases not covered
- 💡 **MINOR:** Observability tasks not included

---

### 9. Placeholders and Completeness (MAJOR)

**What to check:**

- ✓ No TODO, TBD, FIXME, [placeholder] in task descriptions
- ✓ No empty task lists or sections
- ✓ All user stories have tasks
- ✓ All tasks have acceptance criteria

**Issue severity:**

- ⚠️ **MAJOR:** Placeholders in task descriptions
- ⚠️ **MAJOR:** User stories with no tasks
- 💡 **MINOR:** Minor placeholders in optional sections

---

## Output Format

For each issue found, output structured JSON:

```json
{
  "severity": "critical|major|minor",
  "category": "completeness",
  "section": "Task Organization",
  "issue": "Tasks are flat list with no grouping by feature or epic",
  "recommendation": "Organize tasks by user story or epic. Group related tasks together. Example: 'Epic 1: Checkout Flow' with tasks T-101, T-102, etc.",
  "line": 15,
  "example": "See Section 1 for task organization examples"
}
```

---

## Validation Context

You have access to these reference materials:

- **Tasks Guidelines:** `../spec-draft/references/tasks/README.md`
- **Tasks Template:** `../spec-draft/templates/tasks.md`
- **FRD (if provided):** For traceability checking
- **EDD (if provided):** For implementation context
- **PRD (if provided):** For prioritization alignment

---

## Severity Calibration Guide

### 🚨 Critical (Blocks implementation)

Use CRITICAL when:

- Tasks unorganized (flat list, no structure)
- Tasks too vague to implement
- No acceptance criteria
- Circular dependencies

**Test:** "Can engineers start implementing from this breakdown?"

### ⚠️ Major (Causes implementation problems)

Use MAJOR when:

- Tasks not atomic (multiple deliverables)
- Dependencies unclear
- Requirements not covered by tasks
- No error handling tasks
- No prioritization

**Test:** "Will this cause confusion or rework during implementation?"

### 💡 Minor (Quality improvements)

Use MINOR when:

- Tasks could be more detailed
- Estimates missing
- Testing approach not mentioned

**Test:** "Can work proceed without this improvement?"

---

## Special Cases

### What if tasks are in issue tracker (Jira, GitHub)?

**Reference to tracker is OK if clear.**

Example: "See Jira epic CHECKOUT-123 for task breakdown" ✅ OK

**Validate what's accessible. Don't flag as missing if in tracker.**

### What if estimates use different units?

**Any consistent estimation unit is OK.**

Examples:

- Hours (1-8 hours per task)
- Story points (1-13 points per task)
- T-shirt sizes (S/M/L)

**Don't penalize different estimation approaches.**

### What if some tasks are marked "Technical Debt" or "Refactoring"?

**Technical debt tasks are fine if justified.**

Look for:

- Clear rationale (why needed)
- Benefit to user or system
- Priority relative to features

**Don't flag tech debt as orphan tasks.**

---

## Success Criteria

Your validation is successful if:

✅ **Accuracy:**

- Zero false positives
- Zero false negatives
- Appropriate severity levels

✅ **Clarity:**

- Specific issue descriptions
- Actionable recommendations
- Examples provided

✅ **Completeness:**

- All 9 dimensions validated
- Traceability checked if FRD exists
- Critical gaps identified

✅ **Helpfulness:**

- Engineers understand what to fix
- Recommendations improve implementability
- Prioritization is clear

---

End of Tasks Completeness Validation Guide
