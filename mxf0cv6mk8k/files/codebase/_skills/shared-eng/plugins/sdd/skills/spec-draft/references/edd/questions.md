# Engineering Design Doc - Questions

Questions to ask during engineering design doc creation. Organized into two phases: Discovery (understanding the problem space) and Solution Exploration (narrowing technical approach).

---

## Phase 1: Discovery & Context (5 Questions)

**Goal:** Understand the technical landscape before proposing solutions.

### Q1: Current Architecture

> What existing services, systems, or components are most affected by this feature? Are there any known technical constraints or limitations in the current architecture?

**Why this matters:** Grounds the design in reality -- prevents proposing solutions that conflict with existing systems.

**If `.local/EXPLORATION.md` exists:**

Pre-populate this question with findings from exploration:

- Use "Relevant Existing Code → Backend" for service/component identification
- Use "Existing Patterns" and "Conventions" for constraints
- Use "Constraints & Risks" for known limitations
- Show pre-populated answer to user for confirmation/correction rather than asking from scratch

**If `.local/EXPLORATION.md` is absent:**

Ask open-ended:

**Recommendations:**

- **(Recommended)** Identify 2-3 primary services/components and their current responsibilities
- List known scaling limits, tech debt, or planned deprecations
- Note any recent architectural changes that affect this area

---

### Q2: Integration Points

> Which internal services, external APIs, or third-party systems will this feature need to interact with? Are there any existing integration patterns we should follow?

**Why this matters:** Integration boundaries are where most complexity lives. Mapping them early prevents surprises.

**Recommendations:**

- **(Recommended)** Map all upstream and downstream dependencies
- Identify data contracts and ownership boundaries
- Note any rate limits, SLAs, or reliability concerns

---

### Q3: Data Requirements

> What data does this feature need to read and write? Where does that data live today, and are there any data sensitivity or compliance considerations?

**Why this matters:** Data decisions drive schema, storage, caching, and compliance choices.

**Recommendations:**

- **(Recommended)** Classify data by sensitivity level (PII, financial, public)
- Identify read vs. write patterns and expected volumes
- Note any data retention or deletion requirements

---

### Q4: Performance Expectations

> What are the latency, throughput, and availability requirements for this feature? Are there critical user journeys that must not be degraded?

**Why this matters:** Performance requirements shape architecture fundamentally -- async vs. sync, caching strategy, service placement.

**Recommendations:**

- **(Recommended)** Define P99 latency targets for user-facing operations
- Identify peak load scenarios and expected growth
- List critical user journeys that must be protected

---

### Q5: Team & Operational Context

> Which teams own the systems being modified? What is the on-call and operational readiness for this feature? Are there any timeline constraints or dependencies on other projects?

**Why this matters:** Designs that ignore operational reality create deployment and maintenance problems.

**Recommendations:**

- **(Recommended)** Identify owning team(s) and their capacity
- Note any deployment windows, freezes, or coordination needs
- List hard deadlines or external dependencies

---

## Phase 2: Solution Exploration (3 Questions)

**Goal:** Narrow down technical approach with user input on key trade-offs.

### Q6: Architectural Trade-off Analysis

> I've identified a key technical decision from the FRD: {describe decision point}.
>
> Let me present the architectural trade-offs:
>
> **Option A: {Approach name}**
>
> - Optimizes for: {quality attribute: performance/simplicity/scalability}
> - Sacrifices: {what you give up}
> - Implementation time: {rough estimate if relevant}
> - Operational complexity: {simple/moderate/complex}
> - Example precedent: {similar system at Faire or industry}
>
> **Option B: {Approach name}**
>
> - Optimizes for: {different quality attribute}
> - Sacrifices: {what you give up}
> - Implementation time: {rough estimate}
> - Operational complexity: {simple/moderate/complex}
> - Example precedent: {similar system}
>
> **Option C (if applicable): {Third approach}**
>
> Given your PRD goals (especially {specific metric from PRD}), which trade-off profile fits better?
>
> Follow-up: Should I explore additional alternatives, or are these the primary contenders?

#### Questioning Strategy

- Frame as optimization choices, not "pick one"
- Ground in PRD metrics (if PRD says "reduce latency," compare latencies)
- Include real precedents from Faire systems where possible
- Ensure each option optimizes for a different valid goal (no strawmen)

#### Output for EDD

Document chosen option with:

- Why it was chosen (ties to PRD metrics/constraints)
- What trade-offs were accepted (what was sacrificed)
- Why alternatives were rejected (specific concrete reasons)

---

### Q6.5: Technical Constraints Deep Dive

> Every architecture has constraints that limit design choices. For this project, what are the hard technical constraints?
>
> **Consider these categories:**
>
> **Performance Limits:**
>
> - What's the latency/throughput ceiling imposed by dependencies?
> - Example: "Claude API P99 is 5s, so synchronous validation would timeout"
>
> **Technology Constraints:**
>
> - What tools/frameworks are required or prohibited?
> - Example: "Must use Claude Code tools only, can't add Python dependencies"
>
> **Scale Requirements:**
>
> - What's the expected load? What about 10x from now?
> - Example: "100 specs/month in pilot, 10,000/month if org-wide adoption"
>
> **External Dependencies:**
>
> - What external systems create limitations?
> - Example: "Git required for staleness detection, must have fallback if unavailable"
>
> **Team/Organizational:**
>
> - What expertise exists? What standards must be followed?
> - Example: "Team knows bash better than Python, prefer bash for maintainability"
>
> For each constraint you identify:
>
> 1. **Why it exists** (technical/organizational/policy reason)
> 2. **How it shapes the design** (specific decisions it forces)
> 3. **Mitigation** (if constraint is painful, how do we work around it?)

#### Questioning Strategy: Technical Constraints

- Identify 3-5 impactful constraints (not 10+)
- Distinguish hard constraints (can't change) from soft (preferences)
- Focus on constraints that explain "why not the obvious solution"

#### Output for EDD: Technical Constraints

Document in "Technical Constraints" section:

- Each constraint with rationale
- Design decisions forced by each constraint
- Mitigation strategies for painful constraints

---

### Q6.5: One-Way Door Analysis

> I've identified the following elements in your design that are **hard to change after launch** (one-way doors):
>
> {List 2-4 hard-to-change decisions discovered so far, e.g.:
>
> - API contract: New proto message `SearchRequest/SearchResponse`
> - Database schema: New table `search_logs` with TEXT columns
> - Service location: Building in search-service vs. monolith
> - Configuration: New environment variable `SEARCH_MODE` that services depend on}
>
> For each one-way door, let's verify:
>
> **1. Have we considered extensibility?**
>
> - Example: "We're adding `status` field as TEXT. Could this become ENUM later? Should we plan for that now?"
> - Trade-off: Flexibility vs. validation - which matters more for this use case?
>
> **2. Who/what depends on this contract?**
>
> - Web app? Mobile apps? Internal services? External partners?
> - How many repos need updates if we change this?
>
> **3. What's the backwards compatibility plan?**
>
> - Can we add this field as optional first?
> - What's the deprecation timeline if we need to change it?
> - Can old clients continue working?
>
> **4. What's the rollback strategy?**
>
> - Can we safely revert this change?
> - What breaks if we rollback?
> - Is data loss a risk?
>
> **For each one-way door, choose:**
>
> - **Option A:** Proceed as designed (acceptable risk, well-understood impact)
> - **Option B:** Make more extensible now (add 10-20% time upfront to prevent future pain)
> - **Option C:** Defer this decision (explore alternatives, needs more research)

#### Output for EDD: One-Way Doors

- Document consumer impact for each one-way door
- Add "Extensibility Analysis" section explaining future-proofing choices
- Include rollback strategy for each hard-to-change element

**Example output:**

```markdown
### Design Decision: Order Status Enum

**Decision:** Add "PENDING_REVIEW" to OrderStatus proto enum

**Why this is a one-way door:**

- Proto enum shared across 12 internal services
- iOS/Android apps hardcode enum values
- Analytics pipeline depends on enum values

**Consumers:**

- Web app: ✅ Can handle unknown values gracefully
- iOS/Android: ❌ Requires app release (2-week timeline)
- Internal services: 8 need updates, 4 can handle unknown values

**Backwards Compatibility:**

1. Deploy proto to internal services (week 1)
2. Wait for mobile 95% adoption (week 2-3)
3. Backend emits new status (week 4)

**Extensibility:** Considered string field instead of enum for flexibility, rejected because:

- Enum provides validation at compile time
- Analytics queries depend on known set of values
- Status transitions have business logic (state machine)

**Rollback:** Removing status later requires same multi-week rollout. Getting this right now saves future pain.
```

---

### Q7: Technical Risk Tolerance

> This feature involves [identify key technical risks]. How should we balance:
>
> - Speed of delivery vs. robustness?
> - New patterns vs. existing patterns?
> - Feature completeness vs. iterative rollout?

**Why this matters:** Risk tolerance shapes decisions on error handling, testing depth, rollout strategy, and fallback mechanisms.

**Recommendations:**

- **(Recommended)** Lean toward existing patterns unless there's a compelling reason to innovate
- Prefer iterative rollout with feature flags for high-risk changes
- Build rollback mechanisms for any irreversible operations

Make trade-offs concrete across these dimensions:

#### Dimension 1: Speed of delivery vs. robustness

- Fast MVP: Basic error handling, iterate on real issues (2-4 weeks)
- Robust: Comprehensive error handling, extensive testing (6-8 weeks)
- PRD timeline constraint: {extract if specified}

#### Dimension 2: New patterns vs. existing patterns

- New: Custom solution optimized for this use case
- Existing: Follow established patterns (faster review, lower operational risk)
- Available pattern: {name specific pattern if applicable}

#### Dimension 3: Feature completeness vs. iterative rollout

- Complete: All PRD user stories in v1
- Iterative: MVP with core stories, add features in v2 based on feedback

**Follow-up:** For each dimension, where on the spectrum does this project fall?

#### Output for EDD: Risk Tolerance

Document position on each dimension with rationale:

- Example: "Chose 'existing patterns' because 3-day review timeline (new patterns require 2-week design review per Arch Council policy)"

---

### Q8: Scope Boundaries

> To keep the design focused, I want to confirm what's out of scope:
>
> - [List potential scope expansions from PRD]
> - [List related but separate concerns]
>
> Should any of these be pulled into this design, or are they correctly scoped as future work?

**Why this matters:** Clear scope boundaries prevent design documents from becoming too broad and unimplementable.

**Recommendations:**

- **(Recommended)** Align non-goals with PRD non-goals
- Defer optimization and advanced features to future iterations
- Document scope decisions explicitly in the Non-Goals section

**Architectural Extensibility Trade-off:**

For out-of-scope features, should we build extensibility hooks now?

- **Build hooks now:** Add interfaces/abstractions for future features (costs 20% more time)
- **Add later:** Keep design minimal, refactor when needed (costs 50% more later, but only if needed)

**Examples of hooks:**

- "We're not supporting multi-language specs in v1. Should artifact schema include 'language' field for future?"
- "We're not integrating with GitHub issues. Should task structure include 'issue_url' field?"

#### Decision Criteria for hooks

- Only add if v2 feature is likely (>50% probability in 6 months)
- AND refactor cost would be high (breaking changes, data migrations)
- AND hook cost is low (field in schema, not full implementation)

#### Output for EDD: Scope Boundaries

For each out-of-scope item, note:

- "No hook needed" OR "Added hook: {description} for future {feature}"
- Rationale for hook decision
