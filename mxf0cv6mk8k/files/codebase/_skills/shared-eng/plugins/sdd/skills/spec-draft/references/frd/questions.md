# FRD Interactive Questions

2-4 critical questions to guide FRD creation through interactive dialogue. Focus on content that can't be inferred from the PRD.

---

## Design Philosophy

**Sane Defaults Over Questions:**

We apply sensible defaults for structural/formatting decisions and only ask about critical content that varies by feature:

✅ **What we ASK:** Actors, permissions, edge cases, dependencies (varies by feature)
❌ **What we DEFAULT:** Organization (by user story), NFRs (infer from PRD), business rules (none), scope (from PRD)

**Progressive Disclosure:**

- Present 1-2 questions at a time using `AskUserQuestion` tool
- Skip questions if answers are in PRD or description
- Only ask follow-ups if needed for clarity

---

## Applied Defaults (No Questions)

These are automatically applied during FRD generation:

| Aspect                       | Default                               | User Can Change                      |
| ---------------------------- | ------------------------------------- | ------------------------------------ |
| **Scope**                    | All P1 user stories from PRD          | Edit in FRD after generation         |
| **Requirement Organization** | By user story (PRD traceability)      | Reorganize in FRD if needed          |
| **Gherkin Format**           | All requirements use GIVEN-WHEN-THEN  | Required, not optional               |
| **Business Rules**           | No separate section (embed in FR-XXX) | Add section if complex rules emerge  |
| **NFRs**                     | Auto-detect from PRD and feature type | Edit/delete section after generation |
| **Edge Cases**               | Include common categories by default  | Add/remove categories in FRD         |

---

## Question 1: Actors & Permissions (CRITICAL)

### "Who or what will interact with this system?"

**Purpose:** Identify all actors to define permissions and capabilities. This varies widely by feature and can't be reliably inferred.

**Tool:** Use `AskUserQuestion` with multiSelect

**Options (multiSelect: true):**

1. **End users** - Primary users of the feature
   - Description: The main audience, likely from PRD target segment

2. **Admins** - Users with elevated permissions
   - Description: Can perform actions regular users cannot

3. **System processes** - Background jobs, cron tasks, automated workflows
   - Description: Server-side processes that operate without user interaction

4. **External services** - Third-party APIs or integrations
   - Description: Services that send/receive data from your system

5. **Anonymous users** - Unauthenticated visitors
   - Description: Users who haven't logged in or signed up

**Follow-up (if needed):**

- For each selected actor, what are their key capabilities?
- Are there permission differences between actor types?
- Do any actors have rate limits or quotas?

**When to skip:**

- If PRD clearly defines all actors and their roles
- If user's initial description specifies actors

---

## Question 2: State Model (CONDITIONAL)

**Only ask if state transitions detected in PRD.**

**Detection logic:**

```python
# Scan PRD for workflow keywords
workflow_keywords = ["status", "state", "draft", "published", "pending",
                     "approved", "rejected", "active", "archived", "workflow"]

if any_keyword_found(prd, workflow_keywords):
    ask_state_model_question()
else:
    default_to_stateless()
```

**Question:** "I detected potential workflow states in your PRD (found: {detected_keywords}). Does this feature track status over time?"

**Tool:** Use `AskUserQuestion`

**Options:**

1. **No, it's stateless** - Feature doesn't track status (Recommended if detected keywords are incidental)
   - Description: Feature doesn't have workflow states (e.g., search, filtering, display)

2. **Yes, simple workflow** - 2-4 states with clear transitions
   - Description: Basic workflow like Draft → Published or Pending → Completed

3. **Yes, complex workflow** - 5+ states with conditional transitions
   - Description: Multi-step workflow with branching paths and constraints

**Follow-up if "Yes":**

- What are the valid states? (Provide detected list for user to edit)
- What triggers transitions between states?
- Are any transitions forbidden or conditional?

**When to skip:**

- No workflow keywords detected in PRD
- User explicitly states it's stateless in description

---

## Question 3: Edge Case Priorities (SIMPLIFIED)

### "Which edge case categories are most important for this feature?"

**Purpose:** Let user prioritize which edge cases to emphasize, but we'll include common ones by default.

**Tool:** Use `AskUserQuestion` with multiSelect

**Default selections (pre-checked):**

- ✅ Validation failures (most features need this)
- ✅ System failures (always relevant)
- ✅ Empty states (common UX concern)

**Additional options (user can select):**

- Permission issues - Unauthorized access, insufficient permissions
- Concurrent modifications - Multiple users editing same resource
- Scale extremes - Very large or very small data sets

**Note to implementer:**
Even if user doesn't select all categories, include sensible edge cases for common scenarios in generated FRD. This question just helps prioritize emphasis.

**When to skip:**

- Simple, read-only features where edge cases are minimal
- User has already detailed edge cases in PRD

---

## Question 4: External Dependencies (CONDITIONAL)

**Only ask if dependencies detected in PRD.**

**Detection logic:**

```python
# Scan PRD for external service mentions
external_services = ["Stripe", "SendGrid", "Twilio", "AWS", "API",
                     "third-party", "integration", "webhook"]

internal_services = ["authentication", "user profile", "permissions",
                     "catalog", "inventory", "payment"]

if any_service_found(prd, external_services + internal_services):
    ask_dependencies_question()
else:
    default_to_self_contained()
```

**Question:** "I detected mentions of external services in your PRD (found: {detected_services}). What dependencies exist?"

**Tool:** Use `AskUserQuestion` with multiSelect

**Options (multiSelect: true):**

1. **Internal Faire services** - Authentication, user profiles, product catalog, etc.
   - Description: Other Faire systems this feature relies on

2. **External third-party services** - Stripe, SendGrid, analytics platforms, etc.
   - Description: External APIs or integrations required

3. **Specific data** - Taxonomy, historical metrics, user data from other teams
   - Description: Data that must exist before feature can work

4. **None** - Self-contained feature (Recommended if detected mentions are incidental)
   - Description: Feature works independently, no critical dependencies

**Follow-up if dependencies selected:**

- For each dependency: What's the service name and version?
- What happens if it's unavailable?
- Are there SLA expectations?

**When to skip:**

- No dependency keywords detected in PRD
- Feature is obviously self-contained

---

## Summary

**Reduced from 8 questions to 2-4 questions:**

| Question             | When Asked              | Can Skip If                    |
| -------------------- | ----------------------- | ------------------------------ |
| **Q1: Actors**       | Always                  | PRD clearly defines all actors |
| **Q2: State Model**  | If workflow detected    | No workflow keywords in PRD    |
| **Q3: Edge Cases**   | Optional (has defaults) | Simple read-only feature       |
| **Q4: Dependencies** | If services detected    | No service mentions in PRD     |

**Typical flow:**

1. Always ask Q1 (Actors) - 30 seconds
2. Conditionally ask Q2 (State Model) - 1 minute if relevant
3. Optional Q3 (Edge Cases) - 30 seconds, or skip with defaults
4. Conditionally ask Q4 (Dependencies) - 1 minute if detected

**Total time: 2-4 minutes** (down from 10-15 minutes with old questions)

---

## What Gets Auto-Generated (No Questions)

### Scope

- Extract all P1 user stories from PRD
- List in "In Scope" section
- User can edit after generation

### Functional Requirements

- Organized by user story (PRD traceability)
- All use Gherkin format (GIVEN-WHEN-THEN)
- 2-3 scenarios per requirement (happy path + common edge case)
- User can reorganize after generation

### Non-Functional Requirements

- **Performance:** Reference PRD metrics (don't duplicate)
- **Accessibility:** If feature has UI and PRD doesn't mention it, add: "WCAG AA compliance, keyboard navigation"
- **Security:** If feature handles auth/PII and PRD doesn't mention it, add: "TLS 1.3+, authentication required"
- User can delete/modify section after generation

### Edge Cases

- Always include: Validation failures, System failures, Empty states
- Add user-selected priorities
- User can add/remove categories after generation

### Business Rules

- Default: No separate section (embed rules in FR-XXX)
- User can add section if complex rules emerge during writing

---

## Progressive Refinement (First-Time Creation Only)

After generating initial FRD from core questions, the system analyzes for gaps and asks **1-2 targeted follow-ups** to clarify ambiguities.

**When to Use:**

- ✅ First-time FRD creation (no existing frd.md)
- ✅ After initial generation, before writing to disk
- ❌ NOT during regeneration in plan mode

**What to Look For:**

**Gap Detection Categories:**

1. **Vague requirements** - FR-XXX mentions behavior but lacks specifics
   - Example: "The system shall validate input" → Missing: what validation rules?
2. **Missing scenarios** - Happy path covered but edge cases missing
   - Example: FR-002 has successful scenario but no error handling scenario
3. **Unclear state transitions** - If stateful, transitions lack constraints
   - Example: Draft → Published transition has no prerequisites specified
4. **Incomplete actors** - Actor defined but permissions unclear
   - Example: "Admin" listed but capabilities not specified
5. **Missing thresholds** - THEN clauses without specific values
   - Example: "Returns results quickly" → Missing: within 500ms? 2 seconds?

**Refinement Approach:**

### Step 1: Generate initial FRD

- Based on 2-4 core questions
- Create complete FRD structure with all sections

### Step 2: Analyze for gaps

- Scan all FR-XXX requirements for vague language
- Check if scenarios include specific values/thresholds
- Verify state model transitions have constraints (if stateful)
- Ensure actors have defined capabilities

### Step 3: Ask 1-2 targeted follow-up questions

- Be specific about the gap
- Reference the exact requirement (FR-XXX)
- Offer concrete options

**Example Follow-Up Questions:**

❌ **Bad (too vague):** "Can you tell me more about the requirements?"

✅ **Good (specific gap):** "FR-003 mentions 'validation' but doesn't specify format rules. Should I add scenarios for:

1.  Invalid email format
2.  Empty required field
3.  Input exceeding max length"

✅ **Good (missing threshold):** "FR-004 says 'returns search results' but no timing specified. Should I add:

- THEN system displays results within 500ms (P95)
- OR different performance target?"

✅ **Good (state constraint):** "State Model shows Draft → Published transition. What prevents this transition?

1.  Missing required fields (title, description)
2.  Review approval required
3.  No constraints - can publish anytime"

### Step 4: Update FRD with clarifications

- Add refined scenarios inline to existing requirements
- Update THEN clauses with specific thresholds
- Add state transition constraints to State Model section
- Enhance actor capabilities with specific permissions

### Step 5: Document in Clarifications section

- Record what was clarified and why
- Include date and context
- Reference affected requirements

**Example:**

```markdown
## Clarifications

**C-001: Validation Rules for Search Input**

**Question:** FR-003 mentioned validation but didn't specify rules.

**Answer:** Search input must be 1-100 characters, alphanumeric plus spaces. Special characters (@, #, %) treated as literals. Empty input displays all results (no error).

**Impact:** Affects FR-003 (added 3 validation scenarios), FR-004 (added empty input scenario)

**Date:** 2026-02-16
```

**What NOT to Ask:**

- ❌ Re-ask questions already answered in core questions
- ❌ Ask about implementation details (belongs in EDD)
- ❌ Ask about UI pixels or design (belongs in design docs)
- ❌ Ask about organization/structure (follow defaults)
- ❌ Ask more than 2 follow-up questions (keep focused)

**Total Question Budget:**

- Core questions: 2-4 questions
- Progressive refinement: 1-2 follow-up questions
- **Maximum total: 6 questions** for entire FRD creation

---

## Implementation Notes

**For Claude:**

When creating FRD:

1. Use `AskUserQuestion` tool for core questions (2-4)
2. Generate initial FRD structure
3. Analyze for gaps using detection categories above
4. If gaps found, use `AskUserQuestion` for 1-2 targeted follow-ups
5. Update FRD with clarifications
6. Document decisions in Clarifications section
7. Write complete FRD to disk

**Only use progressive refinement for first-time creation. If frd.md exists, enter plan mode instead (no refinement, just review).**
