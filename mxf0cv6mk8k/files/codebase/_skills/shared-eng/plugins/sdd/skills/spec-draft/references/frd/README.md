# FRD Reference Guide

Reference for creating Functional Requirements Docs (FRDs) - the behavioral contract between product vision and technical implementation.

---

## What is an FRD?

**FRD = Behavioral specification defining WHAT the system must do in observable, testable terms.**

| Artifact | Focus                        | Example                                                 |
| -------- | ---------------------------- | ------------------------------------------------------- |
| **PRD**  | Why + Goals + Outcomes       | "Reduce time-to-first-order by 50%"                     |
| **FRD**  | What (observable behavior)   | "System shall return search results within 500ms (P95)" |
| **EDD**  | How (technical architecture) | "Use Elasticsearch with 3-node cluster"                 |

**The FRD is the behavioral contract** that enables engineers to implement, QA to test, designers to design, and PMs to verify scope.

---

## Exploration Integration

Before drafting the FRD, check if codebase exploration has been done:

```bash
ls {spec_dir}/.local/EXPLORATION.md 2>/dev/null
```

**If `EXPLORATION.md` exists** — use it to inform FRD requirements:

| EXPLORATION.md section | How it informs the FRD                                      |
| ---------------------- | ----------------------------------------------------------- |
| Relevant Existing Code | Identify existing behaviors the FRD must preserve or extend |
| External Services      | Surface integration constraints as explicit requirements    |
| Gaps                   | Turn missing capabilities into new FR-XXX entries           |
| Constraints & Risks    | Add edge cases and error conditions to acceptance criteria  |
| Open Questions         | Flag unresolved questions that may affect requirement scope |

**If `EXPLORATION.md` is absent** — proceed normally. FRD is based on PRD and user knowledge.

---

## Core Principles

| Principle               | Guideline                       | Example                                               |
| ----------------------- | ------------------------------- | ----------------------------------------------------- |
| **Observable**          | Describe what users/systems see | "System displays error message" not "validates input" |
| **Deterministic**       | Use "The system shall..."       | Not "should" or "might"                               |
| **Technology-Agnostic** | No frameworks, DBs, languages   | "Persist data" not "Store in PostgreSQL"              |
| **Testable**            | Every requirement verifiable    | Gherkin scenarios with pass/fail                      |
| **Atomic**              | One behavior per requirement    | Split if >6 scenarios needed                          |

---

## FRD Structure

### Core Sections (Always Include)

1. Overview & Scope
2. Actors & Roles
3. Functional Requirements (FR-XXX with Gherkin)
4. Edge Cases & Error Handling

### Conditional Sections (Include When Relevant)

5. **State Model** - If feature has workflow states (draft→published)
6. **Business Rules** - If complex logic not captured in FR-XXX
7. **Non-Functional Requirements** - If not in PRD
8. **Assumptions & Dependencies** - If external services/data needed

---

## Creation Process

### Phase 1: Document Analysis

Read PRD/FRD to extract:

- User stories and priorities
- Functional requirements
- Actors and permissions
- Edge cases

### Phase 2: Core Requirements (2-4 questions)

1. **Actors & Permissions** - Who/what interacts? (multiSelect)
2. **State Model** (conditional) - Does feature track status over time?
3. **Edge Cases** - Which categories matter most? (defaults provided)
4. **Dependencies** (conditional) - External services or data?

### Phase 3: Generate FRD

- One FR-XXX per behavior
- 2-3 Gherkin scenarios per requirement
- Document actors with capabilities
- Include edge cases

### Phase 4: Progressive Refinement (First-Time Only)

Analyze for gaps, ask 1-2 targeted follow-ups:

- Vague requirements → clarify thresholds
- Missing scenarios → add edge cases
- Unclear transitions → define constraints

**Total budget: 6 questions max** (2-4 core + 1-2 refinement)

---

## Functional Requirements Format

**ALL requirements MUST use Gherkin scenarios (GIVEN-WHEN-THEN).**

### Template

```markdown
**FR-001: {Requirement Name}**

The system shall {high-level behavior description}.

**Scenarios:**

**Scenario 1: {Descriptive name}**

- GIVEN {precondition or initial state}
- WHEN {action or trigger occurs}
- THEN {expected system response}
- AND {additional outcome if needed}

**Scenario 2: {Edge case name}**

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}
```

### Why Gherkin is Required

| Audience      | Benefit                                         |
| ------------- | ----------------------------------------------- |
| **QA**        | Direct translation to test cases, no ambiguity  |
| **Engineers** | Concrete examples eliminate "what if" questions |
| **Designers** | Understand all states and transitions           |
| **PMs**       | Verify completeness, catch missing edge cases   |

### Example

```markdown
**FR-001: Brand Search**

The system shall allow users to search for brands by keyword.

**Scenarios:**

**Scenario 1: Successful search with results**

- GIVEN user is on brand discovery page
- WHEN user enters "organic" and clicks search
- THEN system displays matching brands within 500ms (P95)
- AND results sorted by relevance score
- AND maximum 1000 results returned (paginated at 20/page)

**Scenario 2: Search with no results**

- GIVEN user is on brand discovery page
- WHEN user enters query matching no brands
- THEN system displays "No brands found" message
- AND system suggests 3 popular brands based on view count
- AND search query remains in input field

**Scenario 3: Search with special characters**

- GIVEN user is on brand discovery page
- WHEN user enters query with special characters (@, #, %)
- THEN system sanitizes input treating special chars as literals
- AND system performs search on sanitized query
```

### How Many Scenarios Per Requirement?

- **Minimum:** 1 (even simple behaviors benefit from GIVEN-WHEN-THEN)
- **Typical:** 2-3 (happy path + common edge cases)
- **Maximum:** 5-6 (split into multiple requirements if more needed)

---

## Actors & Roles

Define who/what interacts and their permissions.

**Common Types:**

- End User (primary users)
- Admin (elevated permissions)
- System (Background) (cron jobs, automated processes)
- Third-Party Service (external APIs)
- Anonymous User (unauthenticated)

**Example:**

```markdown
### Authenticated Retailer

**Capabilities:**

- Can search brands
- Can view brand details
- Can add brands to favorites
- Cannot modify brand information

### System (Background)

**Capabilities:**

- Updates search index every 5 minutes
- Sends daily digest emails at 9am PT
```

---

## Edge Cases & Error Handling

Define behavior for non-happy-path scenarios.

**Categories:**

- **Validation Failures** - Invalid input, missing data, constraints
- **System Failures** - API errors, timeouts, service unavailable
- **Permission Issues** - Unauthorized access, expired sessions
- **Data Issues** - Empty states, resource not found, concurrent modifications

**Format:**

```markdown
**EC-001: {Scenario Name}**

**Scenario:** {Describe unusual situation}

**Expected Behavior:**

- {System response}
- {User experience}
- {System actions (logging, etc.)}

**Recovery:** {How user/system recovers}
```

**Example:**

```markdown
**EC-001: Search Service Timeout**

**Scenario:** Search service doesn't respond within 5 seconds

**Expected Behavior:**

- Display error: "Search temporarily unavailable. Please try again."
- Preserve user's search query in input field
- Log error for monitoring

**Recovery:** User can retry search immediately
```

---

## State Model (Conditional)

### When to Include

✅ **Include if** feature has workflow states:

- Orders (pending → paid → shipped)
- Content (draft → published → archived)
- Approvals (submitted → reviewing → approved)
- Projects (active → completed → archived)

❌ **Delete if** stateless:

- Search results display
- Form submission (no persistence)
- Read-only views
- One-time actions

### Workflow Detection

Scan PRD for keywords:

- status, state, stage, phase
- draft, pending, submitted, approved, rejected
- active, inactive, archived, deleted
- open, closed, completed, in-progress

If 2+ keywords detected → ask conditional question

### Format

```markdown
**States:**

- Draft
- Active
- Archived
- Deleted

**Valid Transitions:**

| From     | To       | Trigger        |                   Constraints |
| -------- | -------- | -------------- | ----------------------------: |
| Draft    | Active   | User publishes | Must have name and valid data |
| Active   | Archived | User archives  |                          None |
| Archived | Active   | User restores  |                          None |
| Active   | Deleted  | User deletes   |            No active invoices |

**Invalid Transitions:**

- Draft → Deleted (must activate first)
- Deleted → Any (terminal state)
```

---

## Business Rules (Conditional)

✅ **Include if** logic constraints separate from FR-XXX:

- Validation rules (discounts < 50%)
- Calculation logic (tax, pricing)
- Quota limits (max 5 projects per user)

❌ **Delete if** already in FR-XXX

**Format:**

```markdown
**BR-001: Project Limit**

A user may belong to maximum 5 active projects simultaneously.
```

---

## Non-Functional Requirements (Conditional)

✅ **Include if** NOT in PRD:

- Performance (response time, throughput)
- Accessibility (WCAG compliance)
- Security (auth, encryption, PII)
- Availability (uptime targets)

❌ **Delete if** already in PRD

**Example:**

```markdown
### Performance

- System shall respond within 500ms for 95% of requests (P95)
- System shall support 1000 concurrent users

### Accessibility

- Feature shall meet WCAG AA compliance
- All interactive elements keyboard accessible
```

---

## Assumptions & Dependencies (Conditional)

✅ **Include if** relies on:

- External services (Stripe, SendGrid)
- Upstream systems (auth, user profiles)
- Specific data or configurations

❌ **Delete if** self-contained

**Format:**

```markdown
**External Services:**

- Stripe API (v2023-10) - required for payments
- SendGrid - required for emails

**Data Dependencies:**

- User auth system must be operational
- Product catalog must contain 10+ brands

**System Constraints:**

- Browsers: Chrome 110+, Firefox 115+, Safari 16+
- Mobile: iOS 15+, Android 12+
```

---

## Clarifications

Document important decisions made during creation.

**Use for:**

- Ambiguous requirements that were clarified
- Trade-off decisions between approaches
- Assumptions validated/invalidated
- Scope adjustments
- Cross-functional alignment discussions

**Format:**

```markdown
**C-001: {Topic}**

**Question:** {What was unclear?}

**Answer:** {Resolution with rationale, who decided}

**Impact:** {Affected requirements - e.g., FR-003, FR-005}

**Date:** {When clarified}
```

**Example:**

```markdown
**C-001: Session Timeout Behavior**

**Question:** Should "remember me" sessions survive browser restarts?

**Answer:** Yes, "remember me" sessions persist for 30 days. Without "remember me", sessions expire on browser close OR after 24 hours inactivity (whichever first). Decision by Product (Sarah) after reviewing competitors and security requirements.

**Impact:** Affects FR-004 (Session Expiration), FR-006 (Remember Me), Security NFR-002

**Date:** 2026-02-14
```

---

## Validation Checklist

See `validation.md` for complete list. Key items:

- [ ] Purpose links to PRD
- [ ] In/out scope with rationale
- [ ] All actors with capabilities defined
- [ ] All FR-XXX use Gherkin (REQUIRED)
- [ ] Each FR has 1-6 scenarios
- [ ] Scenarios include specific thresholds
- [ ] Edge cases covered (4+ categories)
- [ ] Conditional sections included/deleted appropriately
- [ ] Technology-agnostic throughout
- [ ] Clarifications document key decisions

---

## Common Pitfalls

### Avoid

- ❌ Requirements without Gherkin scenarios
- ❌ Technology decisions (React, PostgreSQL)
- ❌ Implementation details ("use cache", "store in DB")
- ❌ UI layouts ("button in top-right")
- ❌ Vague language without thresholds ("fast", "intuitive")
- ❌ Only happy path (missing edge case scenarios)
- ❌ Weak GIVEN clauses (missing preconditions)
- ❌ Missing thresholds in THEN clauses

### Do

- ✅ Use Gherkin for ALL functional requirements
- ✅ Include 2-3 scenarios per requirement
- ✅ Specify thresholds (500ms, 95%, 5 projects)
- ✅ Cover edge cases with scenarios
- ✅ Define state transitions explicitly
- ✅ Keep technology-agnostic
- ✅ Make every requirement testable
- ✅ Write descriptive scenario names

---

## The Litmus Test

A good FRD enables:

✅ **Engineer** to implement without asking "what should happen?"

- Scenarios provide concrete examples
- GIVEN clauses document preconditions
- THEN clauses specify exact outcomes

✅ **QA** to write tests without guessing

- Each scenario = test case
- No ambiguity about expected behavior

✅ **Designer** to design without redefining behavior

- Scenarios show all states/transitions
- Error messages specified

✅ **PM** to verify scope objectively

- Each PRD user story covered
- Edge cases addressed

**Red flags:**

- ❌ Requirements missing Gherkin
- ❌ Vague THEN clauses without outcomes
- ❌ Only happy path (no edge cases)
- ❌ Missing thresholds/values
- ❌ Scenarios with multiple interpretations

---

## Templates & Additional References

- **Template:** `template.md`
- **Questions:** `questions.md`
- **Validation:** `validation.md` (comprehensive checklist)
