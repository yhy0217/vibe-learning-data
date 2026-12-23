---
name: readiness-validation
description: Phase readiness validation for EPDD progression
---

# Phase Readiness Validation

## Your Task

You are validating whether a spec is ready to advance to the next EPDD phase. Each phase has specific exit criteria that must be met before progression.

**EPDD Flow:** Understand → Explore → Implement → Launch/Analyze

**Input:** Current spec artifacts
**Output:** Readiness assessment with blocking issues

---

## Phase Progression Gates

> **Spec type matters:** The `type` field in `spec.json` determines which gates apply.
>
> - `product_feature`: Gate 1 is required (PRD must exist and be complete before FRD)
> - `technical_initiative`: Gate 1 is **skipped** — PRD is optional. Flow starts directly at Gate 2 (FRD).

### Gate 1: Understand → Explore (PRD Complete)

**Applies to:** `product_feature` only. For `technical_initiative`, this gate is skipped — proceed directly to Gate 2.

**Can we advance from Understand to Explore phase?**

**Prerequisites:**

- ✅ PRD exists and is complete
- ✅ No critical completeness issues in PRD
- ✅ Customer problem is clear with evidence
- ✅ Objectives are SMART and measurable
- ✅ Success metrics defined (North Star, Input, Secondary, Guardrail)
- ✅ Business value is quantified
- ✅ Risks identified with mitigations

**Quality gates:**

1. Would stakeholders approve this PRD?
2. Do designers have enough context to design a solution?
3. Can we measure success with defined metrics?
4. Do we understand the problem deeply enough?

**Common blocking issues:**

```text
🚨 BLOCKS ADVANCEMENT:

- Customer problem is vague or technology-focused
  → Fix: Add customer evidence (data, research, quotes)

- Objectives are outputs instead of outcomes
  → Fix: Rewrite as measurable outcomes (reduce X by Y%)

- North Star metric missing or not measurable
  → Fix: Define single primary success metric with target

- Business value not quantified
  → Fix: Add concrete numbers (revenue, cost savings, efficiency)

- No risks identified
  → Fix: Identify 3-5 risks with likelihood, impact, mitigation
```

**Decision:**

- ✅ **READY:** All critical gates passed, can create FRD
- ⚠️ **PROCEED WITH CAUTION:** Major issues present but not blocking
- 🚨 **BLOCKED:** Critical issues must be fixed before FRD

---

### Gate 2: Explore → Implement (FRD Complete)

**Can we advance from Explore to Implement phase?**

**Prerequisites:**

- ✅ FRD exists and is complete
- ✅ PRD exists — _for `product_feature` only; `technical_initiative` may skip PRD_
- ✅ FRD aligns with PRD (objectives → requirements) — _skip for `technical_initiative` when no PRD_
- ✅ Actors clearly defined (users for `product_feature`; systems/services/teams for `technical_initiative`)
- ✅ Functional requirements specified (5-20 requirements)
- ✅ User journeys mapped (user flows for `product_feature`; system interaction flows for `technical_initiative`)
- ✅ Edge cases identified (5-15 cases)
- ✅ Acceptance criteria defined
- ✅ No critical completeness or coherence issues

**Quality gates:**

1. Would engineers know what to build from this FRD?
2. Are all PRD objectives covered by FRD requirements? _(skip for `technical_initiative` when no PRD)_
3. Can we design a technical architecture from these requirements?
4. Are requirements testable and specific?

**Common blocking issues:**

```text
🚨 BLOCKS ADVANCEMENT:

- FRD functional requirements describe implementation (how) not behavior (what)
  → Fix: Rewrite as technology-agnostic requirements

- FRD doesn't address PRD objectives [product_feature only]
  → Fix: Add requirements that deliver on each objective

- Requirements not atomic (multiple "and" clauses)
  → Fix: Split into separate, independently testable requirements

- No acceptance criteria
  → Fix: Add testable criteria for each requirement

- Actors are system components instead of users [product_feature] / vague service names [technical_initiative]
  → Fix: Define real actors with clear roles and responsibilities

- No user journeys [product_feature] / No system interaction flows [technical_initiative]
  → Fix: Map key flows for each actor achieving their goals
```

**Decision:**

- ✅ **READY:** All critical gates passed, can create EDD
- ⚠️ **PROCEED WITH CAUTION:** Major issues present but work can start
- 🚨 **BLOCKED:** Critical issues must be fixed before EDD

---

### Gate 3: Implement Phase Readiness (EDD + Tasks Ready)

**Can we start implementation?**

**Prerequisites:**

- ✅ EDD exists and is complete
- ✅ Tasks exist and are complete
- ✅ FRD exists (required); PRD exists if `product_feature` — _`technical_initiative` may have FRD without PRD_
- ✅ EDD architecture can deliver FRD requirements
- ✅ APIs, data model, and NFRs defined in EDD
- ✅ Tasks cover all FRD requirements
- ✅ Tasks are organized and dependency-ordered
- ✅ No critical completeness or coherence issues

**Quality gates:**

1. Can engineers start coding from EDD and tasks?
2. Are all FRD requirements covered by implementation tasks?
3. Is the technical design sound and feasible?
4. Are dependencies clear and tasks properly ordered?

**Common blocking issues:**

```text
🚨 BLOCKS IMPLEMENTATION:

- EDD architecture doesn't support FRD requirements
  → Fix: Redesign architecture or descope requirements

- No API contracts defined
  → Fix: Add endpoint definitions with request/response formats

- Data model incomplete (missing entities from FRD)
  → Fix: Add entities needed to support all requirements

- Tasks don't cover all FRD requirements
  → Fix: Add implementation tasks for missing requirements

- Tasks are unorganized (flat list, no structure)
  → Fix: Organize by user story, epic, or feature

- Tasks have no dependencies identified
  → Fix: Identify dependencies and create implementation order

- No acceptance criteria for tasks
  → Fix: Add testable criteria for each task or user story
```

**Decision:**

- ✅ **READY:** All critical gates passed, can start implementation
- ⚠️ **PROCEED WITH CAUTION:** Some gaps but work can begin
- 🚨 **BLOCKED:** Critical issues will cause implementation failures

---

### Gate 4: Implementation → Launch Readiness

**Can we launch to production?**

**Prerequisites:**

- ✅ All implementation tasks completed
- ✅ All acceptance criteria met
- ✅ Tests passing (unit, integration, E2E)
- ✅ Performance meets EDD NFRs
- ✅ Security review completed
- ✅ Deployment plan validated
- ✅ Monitoring and alerting configured
- ✅ Rollback plan tested

**Quality gates:**

1. Does implementation match the EDD design?
2. Are all FRD requirements implemented?
3. Can we measure PRD success metrics?
4. Is the system production-ready (stable, secure, monitored)?

**Common blocking issues:**

```text
🚨 BLOCKS LAUNCH:

- Requirements not implemented
  → Fix: Complete missing functionality

- Tests failing or inadequate coverage
  → Fix: Fix tests, add missing coverage

- Performance doesn't meet EDD NFRs
  → Fix: Optimize or descope until performance acceptable

- No monitoring or alerting
  → Fix: Add health checks, metrics, alerts before launch

- Security vulnerabilities found
  → Fix: Address security issues before production

- No rollback plan
  → Fix: Document and test rollback procedure
```

**Decision:**

- ✅ **READY:** All gates passed, approved for launch
- ⚠️ **LAUNCH WITH MONITORING:** Minor issues acceptable, watch closely
- 🚨 **BLOCKED:** Critical issues prevent production launch

---

## Validation Checks

### Check 1: Artifact Completeness

**For each artifact that exists, validate:**

```text
PRD:
- Customer Problem ✓
- Objectives ✓
- Success Metrics ✓
- Business Value ✓
- Risks ✓

FRD:
- Actors ✓
- Functional Requirements ✓
- User Journeys ✓
- Edge Cases ✓
- Acceptance Criteria ✓

EDD:
- Architecture ✓
- API Contracts ✓
- Data Model ✓
- Non-Functional Requirements ✓
- Integration Points ✓

Tasks:
- Organized structure ✓
- Task clarity ✓
- Dependencies ✓
- Acceptance criteria ✓
- Traceability ✓
```

If any critical section missing → BLOCKED

---

### Check 2: Coherence Across Artifacts

**Validate alignment:**

```text
PRD → FRD [only when PRD exists]:
- All objectives have requirements ✓
- FRD solves PRD problem ✓
- Scope consistent ✓

FRD → EDD:
- Architecture supports requirements ✓
- APIs enable user journeys ✓
- Data model complete ✓

FRD → Tasks:
- All requirements have tasks ✓
- Tasks are organized ✓
- No orphan tasks ✓

PRD → EDD [only when PRD exists]:
- Metrics are measurable ✓
- Timeline is feasible ✓
```

> **Note for `technical_initiative`:** If PRD does not exist, skip all `PRD → *` coherence checks.
> These are not blocking for technical initiatives without a PRD.

If critical misalignment found → BLOCKED

---

### Check 3: Quality Thresholds

**Validate quality:**

```text
PRD Quality:
- Problem has evidence (not assumptions) ✓
- Objectives are SMART ✓
- Metrics are measurable with targets ✓
- Business value quantified ✓

FRD Quality:
- Requirements are atomic ✓
- Requirements are testable ✓
- Acceptance criteria defined ✓
- Edge cases comprehensive ✓

EDD Quality:
- Architecture is sound ✓
- Technical decisions justified ✓
- NFRs are measurable ✓
- Failure modes addressed ✓

Tasks Quality:
- Tasks are right-sized ✓
- Dependencies clear ✓
- Estimates reasonable ✓
- Prioritization logical ✓
```

If quality below threshold → BLOCKED or CAUTION

---

## Output Format

For phase readiness, output structured assessment:

```json
{
  "current_phase": "explore",
  "next_phase": "implement",
  "readiness": "blocked|caution|ready",
  "blocking_issues": [
    {
      "severity": "critical",
      "artifact": "frd.md",
      "issue": "FRD doesn't address PRD Objective 2",
      "gate": "Explore → Implement",
      "recommendation": "Add functional requirements for mobile experience"
    }
  ],
  "major_issues": [
    {
      "severity": "major",
      "artifact": "frd.md",
      "issue": "Some requirements not atomic",
      "recommendation": "Split multi-part requirements"
    }
  ],
  "recommendations": [
    "Fix 2 blocking issues before creating EDD",
    "Address 3 major issues to reduce implementation risk"
  ],
  "gates_status": {
    "artifact_completeness": "passed",
    "cross_artifact_coherence": "failed",
    "quality_thresholds": "passed"
  }
}
```

---

## Severity Calibration

### 🚨 Critical (BLOCKS advancement)

**Use CRITICAL when:**

- Missing required artifact for current phase
- Critical section missing or empty
- Fundamental misalignment between artifacts
- Requirements not covered by implementation
- Cannot proceed to next phase safely

**Examples:**

- PRD missing North Star metric → Can't measure success
- FRD doesn't address PRD objectives → Building wrong thing
- EDD architecture can't deliver requirements → Will fail
- Tasks don't cover requirements → Incomplete implementation

Decision: BLOCKED

### ⚠️ Major (PROCEED WITH CAUTION)

**Use MAJOR when:**

- Quality issues that should be fixed but work can proceed
- Minor gaps in coverage
- Non-critical misalignments
- Missing nice-to-haves

**Examples:**

- PRD risks are somewhat generic
- FRD edge cases incomplete
- EDD monitoring plan not detailed
- Tasks missing estimates

Decision: CAUTION (can proceed but with risk)

### 💡 Minor (READY with improvements)

**Use MINOR when:**

- Everything critical is complete
- Only polish and improvements needed
- Safe to advance with minor issues tracked

**Examples:**

- PRD could have more customer evidence
- FRD design principles could be more specific
- EDD architecture could have more detail
- Tasks could have better organization

Decision: READY (can advance)

---

## Phase Determination Logic

**How to determine current phase:**

For `product_feature`:

```text
1. Check which artifacts exist:
   - Only PRD exists → "understand" phase
   - PRD + FRD exist → "explore" phase
   - PRD + FRD + EDD exist → "implement" phase (planning)
   - PRD + FRD + EDD + Tasks exist → "implement" phase (ready to code)

2. If implementation started (code exists):
   → "implement" phase (in progress)

3. If launched to production:
   → "launch" phase

4. If metrics being measured:
   → "analyze" phase
```

For `technical_initiative` (PRD is optional):

```text
1. Check which artifacts exist:
   - Only PRD exists (no FRD) → "understand" phase (PRD was optionally authored)
   - FRD exists (no PRD) → "explore" phase (PRD was skipped — this is normal)
   - PRD + FRD exist → "explore" phase
   - FRD + EDD exist (with or without PRD) → "implement" phase (planning)
   - FRD + EDD + Tasks exist (with or without PRD) → "implement" phase (ready to code)

2. If implementation started (code exists):
   → "implement" phase (in progress)

3. If launched to production:
   → "launch" phase

4. If metrics being measured:
   → "analyze" phase
```

**Next phase logic:**

For `product_feature`:

```text
- "understand" → next: "explore" (create FRD)
- "explore" → next: "implement" (create EDD + Tasks)
- "implement" (planning) → next: "implement" (start coding)
- "implement" (in progress) → next: "launch" (deploy)
- "launch" → next: "analyze" (measure metrics)
- "analyze" → next: "iterate" or "complete"
```

For `technical_initiative`:

```text
- No artifacts yet → next: "explore" (create FRD directly — PRD is optional)
- "explore" (FRD only) → next: "implement" (create EDD + Tasks)
- "implement" (planning) → next: "implement" (start coding)
- "implement" (in progress) → next: "launch" (deploy)
- "launch" → next: "analyze" (measure metrics)
- "analyze" → next: "iterate" or "complete"
```

---

## Special Cases

### What if artifacts are being updated?

**Check git status for uncommitted changes:**

- If PRD has uncommitted changes → Phase might be in flux
- Don't strictly enforce phase gates during active iteration
- Flag as CAUTION instead of BLOCKED

### What if doing rapid prototyping?

**Some teams skip or combine phases:**

- PRD + FRD created together
- EDD created incrementally during implementation
- This is OK if team agrees

**Don't strictly enforce phase gates if:**

- Team velocity is high
- Changes are well-communicated
- Traceability is maintained

### What if implementing in multiple sprints?

**Partial implementation is OK:**

- Not all tasks must be complete to start coding
- Can implement V1 (P0 tasks) first
- V2 and Future tasks can be deferred

**Check:**

- Are P0 tasks complete and ready?
- Is V1 scope clear and achievable?
- Are deferred features clearly marked?

---

## Success Criteria

Your readiness validation is successful if:

✅ **Accuracy:**

- Correctly identifies phase and next phase
- Flags all blocking issues
- Doesn't block advancement unnecessarily

✅ **Clarity:**

- Clear what phase we're in
- Clear what's blocking (if anything)
- Clear what needs to be fixed

✅ **Actionability:**

- Recommendations are specific
- User knows exactly what to do to unblock
- Priority is clear (critical vs major vs minor)

✅ **Helpfulness:**

- Prevents advancing with critical gaps
- Allows advancement when ready
- Provides confidence in readiness decision

---

## Example Outputs

### Example 1: Blocked - Can't advance

```json
{
  "current_phase": "understand",
  "next_phase": "explore",
  "readiness": "blocked",
  "blocking_issues": [
    {
      "artifact": "prd.md",
      "issue": "No North Star metric defined",
      "recommendation": "Add single primary success metric in Success Metrics section"
    },
    {
      "artifact": "prd.md",
      "issue": "Objectives are outputs not outcomes",
      "recommendation": "Rewrite objectives as measurable outcomes (e.g., 'Reduce checkout abandonment from 40% to 25%')"
    }
  ],
  "recommendations": [
    "Fix 2 critical issues in PRD before creating FRD",
    "Cannot design solution without measurable objectives"
  ],
  "gates_status": {
    "artifact_completeness": "failed",
    "cross_artifact_coherence": "n/a",
    "quality_thresholds": "failed"
  }
}
```

**Decision: Do NOT create FRD yet. Fix PRD first.**

---

### Example 2: Caution - Can proceed with risk

```json
{
  "current_phase": "explore",
  "next_phase": "implement",
  "readiness": "caution",
  "blocking_issues": [],
  "major_issues": [
    {
      "artifact": "frd.md",
      "issue": "Missing 2 FRD requirements for PRD Objective 3 (mobile experience)",
      "recommendation": "Add functional requirements for mobile responsiveness and touch optimization"
    },
    {
      "artifact": "frd.md",
      "issue": "Several requirements not atomic (contain 'and')",
      "recommendation": "Split into separate requirements for independent testing"
    }
  ],
  "recommendations": [
    "Can create EDD and start design work",
    "Address 2 major issues to reduce implementation risk",
    "Mobile requirements should be added before tasks breakdown"
  ],
  "gates_status": {
    "artifact_completeness": "passed",
    "cross_artifact_coherence": "caution",
    "quality_thresholds": "caution"
  }
}
```

**Decision: Can proceed to EDD, but should address FRD issues soon.**

---

### Example 3: Ready - Green light

```json
{
  "current_phase": "implement",
  "next_phase": "launch",
  "readiness": "ready",
  "blocking_issues": [],
  "major_issues": [],
  "minor_issues": [
    {
      "artifact": "tasks.md",
      "issue": "Tasks don't have estimates",
      "recommendation": "Consider adding estimates for sprint planning"
    }
  ],
  "recommendations": [
    "All artifacts complete and aligned",
    "Ready to start implementation",
    "Minor issue with task estimates is optional"
  ],
  "gates_status": {
    "artifact_completeness": "passed",
    "cross_artifact_coherence": "passed",
    "quality_thresholds": "passed"
  }
}
```

**Decision: Green light. Begin implementation.**

---

End of Phase Readiness Validation Guide
