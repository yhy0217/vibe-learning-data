---
references:
  - prd.md
  - { figma url -- if applicable }
last_modified_at: { last modified date time }
---

# FRD: {FEATURE_NAME}

---

## Overview & Scope

### Purpose

{1-2 paragraphs describing what this feature does and how it relates to PRD goals.

Example:
"This feature enables retailers to search for brands by category, location, and product type. It supports the PRD goal of 'reducing time-to-first-order by 50%.'"}

**Link to PRD:** [PRD](prd.md)

---

### In Scope

{List specific capabilities, platforms, users, and features included in this release.

Be concrete - avoid vague statements like "search functionality." Instead: "Keyword search across brand names and descriptions."}

**Capabilities:**

- {Specific capability 1}
- {Specific capability 2}
- {Specific capability 3}

**Platforms:**

- {Platform 1 - e.g., Web desktop, iOS native}
- {Platform 2}

**User Types:**

- {User type 1 - be specific about roles/permissions}
- {User type 2}

---

### Out of Scope

{Explicitly list what is NOT included and explain why.

Rationale options:

- Phase 2/3 deferral based on priority
- Low usage/impact (<X% of users)
- Technical complexity vs. business value
- Requires dependencies not ready for MVP}

**Not Included:**

- {Excluded feature/capability 1} - {Rationale}
- {Excluded feature/capability 2} - {Rationale}
- {Excluded feature/capability 3} - {Rationale}

---

## Actors & Roles

{Define who or what interacts with the system and their permissions.

See README Section 2 for actor types and examples.}

### {Actor Type 1 - e.g., Authenticated Retailer}

**Capabilities:**

- Can {action 1}
- Can {action 2}
- Can {action 3}
- Cannot {forbidden action}

---

### {Actor Type 2 - e.g., Brand Admin}

**Capabilities:**

- Can {action 1}
- Can {action 2}
- Cannot {forbidden action}

---

### {Actor Type 3 - e.g., System (Background)}

**Capabilities:**

- {Automated action 1 - e.g., "Updates search index every 5 minutes"}
- {Automated action 2}

---

### {Actor Type 4 - e.g., Third-Party Service}

**Capabilities:**

- {Integration capability}
- {Permission constraints - e.g., "No write permissions"}

---

## Functional Requirements

{Specify WHAT the system must do using deterministic language: "The system shall..."

Each requirement must be:

- Atomic (one behavior)
- Observable (can be seen/verified)
- Testable (pass/fail criteria)
- Technology-agnostic (no implementation details)

**REQUIRED FORMAT:** All functional requirements MUST use Gherkin scenarios (GIVEN-WHEN-THEN).

This format:

- Makes requirements concrete and testable
- Eliminates ambiguity about preconditions and expected outcomes
- Provides clear examples for QA, engineers, and designers
- Documents both happy path and edge cases in consistent structure

See README Section 3 for detailed guidance and examples.}

### {Functional Area 1 - e.g., Search Input & Submission}

#### FR-001: {Requirement Name}

The system shall {high-level behavior description}.

**Scenarios:**

#### Scenario 1: {Descriptive scenario name - e.g., "Successful search with results"}

- GIVEN {precondition or initial state - e.g., "user is on the brand discovery page"}
- WHEN {action or trigger occurs - e.g., "user enters 'organic' and clicks search"}
- THEN {expected system response - e.g., "system displays matching brands within 500ms"}
- AND {additional outcome if needed - e.g., "results are sorted by relevance"}

#### Scenario 2: {Descriptive scenario name - e.g., "Search with no results"}

- GIVEN {precondition or initial state}
- WHEN {action or trigger occurs}
- THEN {expected system response}
- AND {additional outcome if needed}

#### Scenario 3: {Descriptive scenario name - optional, for edge cases}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}

---

#### FR-002: {Requirement Name}

The system shall {high-level behavior description}.

**Scenarios:**

#### FR-002 Scenario 1: {Scenario name}

- GIVEN {precondition or initial state}
- WHEN {action or trigger occurs}
- THEN {expected system response}
- AND {additional outcome if needed}

#### FR-002 Scenario 2: {Scenario name}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}

---

#### FR-003: {Requirement Name}

The system shall {high-level behavior description}.

**Scenarios:**

#### FR-003 Scenario 1: {Scenario name}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}
- AND {additional outcome}

---

### {Functional Area 2 - e.g., Search Results Display}

#### FR-004: {Requirement Name}

The system shall {high-level behavior description}.

**Scenarios:**

#### FR-004 Scenario 1: {Scenario name}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}

#### FR-004 Scenario 2: {Scenario name}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}

---

#### FR-005: {Requirement Name}

The system shall {high-level behavior description}.

**Scenarios:**

#### FR-005 Scenario 1: {Scenario name}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}

---

### {Functional Area 3 - e.g., Filtering}

#### FR-006: {Requirement Name}

The system shall {high-level behavior description}.

**Scenarios:**

#### FR-006 Scenario 1: {Scenario name}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}

#### FR-006 Scenario 2: {Scenario name}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}

---

#### FR-007: {Requirement Name}

The system shall {high-level behavior description}.

**Scenarios:**

#### FR-007 Scenario 1: {Scenario name}

- GIVEN {precondition}
- WHEN {action}
- THEN {expected response}

---

## Edge Cases & Error Handling

{Define behavior for non-happy-path scenarios.

Categories:

- Validation Failures (invalid input, missing data, constraint violations)
- System Failures (API errors, timeouts, service unavailable)
- Permission Issues (unauthorized access, expired sessions)
- Data Issues (empty states, resource not found, concurrent modifications)

See README Section 4 for format and examples.}

### EC-001: {Scenario Name}

**Scenario:** {Describe the unusual situation - be specific}

**Expected Behavior:**

- {What should happen - specific system response}
- {What user sees - error message, preserved state}
- {What system does - logging, monitoring}

**Recovery:** {How user/system recovers from this state}

---

### EC-002: {Scenario Name}

**Scenario:** {Describe the unusual situation}

**Expected Behavior:**

- {System response}
- {User experience}
- {System actions}

**Recovery:** {Recovery path}

---

### EC-003: {Scenario Name}

**Scenario:** {Describe the unusual situation}

**Expected Behavior:**

- {System response}
- {User experience}

**Recovery:** {Recovery path}

---

### EC-004: {Scenario Name}

**Scenario:** {Describe the unusual situation}

**Expected Behavior:**

- {System response}

**Recovery:** {Recovery path}

---

## State Model (Conditional)

{✅ INCLUDE if your feature has workflow states:

- Orders (pending → paid → shipped)
- Content (draft → published → archived)
- Approvals (submitted → reviewing → approved)
- Projects (active → completed → archived)

❌ DELETE if your feature is stateless:

- Search results display
- Simple form submission
- Static content pages
- Read-only views

See README Section 5 for detailed guidance and examples.}

### States

- {State 1}
- {State 2}
- {State 3}
- {State 4}

### Valid Transitions

| From      | To        | Trigger                  |              Constraints |
| --------- | --------- | ------------------------ | -----------------------: |
| {State 1} | {State 2} | {What causes transition} | {Rules that must be met} |
| {State 2} | {State 3} | {Trigger}                |  {Constraints or "None"} |
| {State 3} | {State 2} | {Trigger}                |            {Constraints} |
| {State 2} | {State 4} | {Trigger}                |            {Constraints} |
| {State 3} | {State 4} | {Trigger}                |            {Constraints} |

### Invalid Transitions

- {From} → {To} - {Rationale for why this transition is forbidden}
- {From} → {To} - {Rationale}

### State Diagram (Optional)

```text
[State 1] --> [State 2] --> [State 3]
              |              |
              +--> [State 4] <--+
```

---

## Business Rules (Conditional)

{✅ INCLUDE if you have logic constraints separate from functional requirements:

- Validation rules (discounts < 50%)
- Calculation logic (tax, pricing)
- Quota limits (max 5 projects per user)
- Permission rules (admins can X, users only Y)

❌ DELETE if rules are already captured in FR-XXX requirements.

See README Section 6 for examples.}

### BR-001: {Rule Name}

{Statement of the business rule - clear constraint or logic}

---

### BR-002: {Rule Name}

{Statement of the business rule}

---

### BR-003: {Rule Name}

{Statement of the business rule}

---

## Non-Functional Requirements (Conditional)

{✅ INCLUDE if these requirements are NOT already defined in PRD:

- Performance expectations (response time, throughput, scalability)
- Accessibility requirements (WCAG compliance, screen reader support)
- Security requirements (authentication, encryption, PII handling)
- Availability/uptime (SLA targets, maintenance windows)
- Audit/logging needs

❌ DELETE if already covered in PRD or not applicable.

See README Section 7 for categories and examples.}

### Performance

- The system shall {performance requirement with threshold}
- The system shall {scalability requirement}
- {Operation} shall complete within {time/resource threshold}

### Accessibility

- The feature shall {accessibility requirement with standard - e.g., "meet WCAG AA compliance"}
- {Interactive elements} shall be {keyboard/screen reader requirement}
- {Feature} shall {inclusive design requirement}

### Security

- {Data/transmission} shall {security requirement with standard}
- {Authentication/authorization} shall {security control}
- {Sensitive data} shall {protection requirement}

### Availability

- The system shall maintain {uptime percentage} availability
- Maintenance windows shall {timing and notification requirement}

---

## Assumptions & Dependencies (Conditional)

{✅ INCLUDE if your feature relies on:

- External services (payment APIs, email services)
- Upstream systems (authentication, user profiles)
- Data from other teams
- Specific versions or configurations

❌ DELETE if feature is self-contained with no external dependencies.

See README Section 8 for format and examples.}

### External Services

- {Service name} ({version}) - {What it provides and why required}
- {Service name} - {Dependency description}

### Data Dependencies

- {What data must exist} - {Where it comes from}
- {Upstream data requirement} - {Source and format}

### System Constraints

- {Browser/device requirement} - {Minimum versions}
- {System capability requirement} - {Why needed}

### Upstream Services

- {Service name} must provide {capability}
- {Integration point} must support {requirement}

---

## Open Questions

{Track unresolved questions during the Explore phase.

⚠️ Delete this section before finalizing FRD - all questions should be resolved before moving to Implement phase.}

- [ ] **Q1:** {Question that needs resolution}
  - **Impact:** {What depends on this answer - what's blocked?}
  - **Owner:** {Who will resolve this}
  - **Due Date:** {When we need an answer}
  - **Resolution:** {TBD - fill in once resolved}

- [ ] **Q2:** {Question that needs resolution}
  - **Impact:** {What depends on this answer}
  - **Owner:** {Who will resolve this}
  - **Due Date:** {When we need an answer}
  - **Resolution:** {TBD}

---

## Clarifications

{Document important decisions made during FRD creation that provide context for future readers.

Use this section to record:

- Ambiguous requirements that were clarified
- Assumptions that were validated
- Trade-offs that were decided
- Context that explains "why" behind requirements

Keep this section even after finalizing - it provides valuable historical context.

See README for examples of good clarifications.}

### C-001: {Topic or Area}

**Question:** {What was unclear or ambiguous?}

**Answer:** {How it was resolved - include who decided and rationale}

**Impact:** {Which requirements were affected - e.g., "Affects FR-003, FR-005"}

**Date:** {When this was clarified}

---

### C-002: {Topic or Area}

**Question:** {What needed clarification?}

**Answer:** {Resolution with rationale}

**Impact:** {Affected requirements}

**Date:** {When clarified}

---

### C-003: {Topic or Area}

**Question:** {What was decided?}

**Answer:** {Decision and reasoning}

**Impact:** {Scope or requirements affected}

**Date:** {When decided}

---

## Sign-off

{Optional: Track approval from key stakeholders before moving to Implement phase.

Delete if your team doesn't require formal sign-off.}

- [ ] **Product:** {Name} - {Date}
- [ ] **Design:** {Name} - {Date}
- [ ] **Engineering:** {Name} - {Date}
- [ ] **Leadership:** {Name} - {Date} (if required)

---

## Validation Checklist

{Use before finalizing FRD - ensure all critical elements are covered.

See README Validation Checklist section for complete list.}

### Checklist: Overview & Scope

- [ ] Purpose clearly stated with link to PRD
- [ ] In-scope capabilities listed specifically
- [ ] Out-of-scope items with rationale

### Checklist: Actors & Roles

- [ ] All actor types identified (users, systems, services)
- [ ] Permissions/capabilities defined per actor
- [ ] Forbidden actions specified where relevant

### Checklist: Functional Requirements

- [ ] All requirements numbered (FR-001, FR-002...)
- [ ] Deterministic language ("The system shall...")
- [ ] Each requirement is atomic (one behavior)
- [ ] Each requirement is observable and testable
- [ ] All requirements use Gherkin scenarios (GIVEN-WHEN-THEN) - REQUIRED
- [ ] Each requirement has 1-6 scenarios (split if more needed)
- [ ] Scenarios include specific thresholds and values
- [ ] No technology decisions leaked in

### Edge Cases

- [ ] Validation failures covered
- [ ] System failures covered
- [ ] Permission issues covered
- [ ] Empty states covered
- [ ] Recovery paths defined

### Conditional Sections

- [ ] State Model included if workflow (or deleted if stateless)
- [ ] Business Rules included if complex logic (or deleted if in FR-XXX)
- [ ] NFRs included if not in PRD (or deleted if covered)
- [ ] Assumptions documented if external dependencies (or deleted if self-contained)

### Documentation Quality

- [ ] Clarifications section documents key decisions with context
- [ ] Important trade-offs and alternatives explained
- [ ] Open Questions resolved (section deleted if finalized)

### Quality Standards

- [ ] Technology-agnostic throughout
- [ ] Testable by QA without technical knowledge
- [ ] No UI pixel specifications
- [ ] No implementation strategies
- [ ] Clear separation from PRD (why) and EDD (how)
