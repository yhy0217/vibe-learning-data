# PRD Interactive Questions

10 questions across 3 phases to guide PRD creation through interactive, multiple-choice dialogue.

---

## Phase 1: Understanding the Opportunity (5 Questions)

### Q1: Customer Problem

#### "What customer problem are you trying to solve?"

Probe for:

- Who is affected? (brands, retailers, internal teams)
- What pain point are they experiencing?
- What evidence suggests this is a real problem?

**Options (if user needs guidance):**

1. **Discovery problem** - Customers can't find what they need (Recommended for marketplace features)
2. **Efficiency problem** - A process takes too long or requires too many steps
3. **Trust/safety problem** - Customers lack confidence or feel at risk
4. **Engagement problem** - Customers don't return or use key features
5. **Other** - Describe the problem in your own words

**Follow-up:** "Can you share 2-3 pieces of evidence? (data, quotes, support tickets, research)"

---

### Q2: Target Users

#### "Who is most affected by this problem?"

**Options:**

1. **Small retailers** (under 10 orders/month) - Larger volume, simpler needs
2. **Medium retailers** (10-100 orders/month) - Moderate volume, more complexity
3. **Large retailers** (100+ orders/month) - High touch, custom requirements
4. **New brands** (first 90 days on platform) - Onboarding and discovery focus
5. **Established brands** (90+ days) - Growth and optimization focus
6. **Internal teams** (ops, support, data) - Tooling and efficiency focus
7. **Multiple segments** - Describe which segments and priority order

**Follow-up:** "How many users are in this segment? What's the business value?"

---

### Q3: Objectives

#### "What is the primary objective for this feature?"

**Options:**

1. **Increase adoption** - Get more users to use an existing or new capability (Recommended for new features)
2. **Improve efficiency** - Reduce time/steps for an existing workflow
3. **Increase revenue** - Drive GMV, signups, or conversions
4. **Reduce churn** - Keep users from leaving or disengaging
5. **Improve quality** - Better accuracy, reliability, or trust
6. **Other** - Describe in your own words

**Follow-up:** "Is there a secondary objective as well?"

---

### Q4: Success Metrics

#### "How will you measure success?"

Guide the user through the Faire metrics framework:

**North Star Metric** (primary success indicator):

1. "Increase [metric] by [X]%" (Recommended format)
2. "Reduce [metric] from [X] to [Y]"
3. "Achieve [X]% adoption within [timeframe]"
4. Help me define this

**Input Metric** (leading indicator we can influence):

1. "Increase [action] completion rate"
2. "Reduce time to [milestone]"
3. "Increase [engagement metric] by [X]%"
4. Help me define this

**Secondary Metric** (additional positive outcome):

1. Suggest based on feature type
2. Help me define this

**Guardrail Metric** (metric to protect):

1. "Maintain [metric] above [threshold]"
2. "Keep [negative metric] below [threshold]"
3. Help me define this

---

### Q5: Key Risks

#### "What might prevent this from succeeding?"

**Options (select all that apply):**

1. **Technical complexity** - Hard to build, uncertain feasibility
2. **User adoption** - Users may not discover or use the feature
3. **Scope creep** - Requirements may expand beyond what's achievable
4. **Data quality** - Depends on data that may be incomplete or inaccurate
5. **Cross-team dependencies** - Requires coordination with other teams
6. **Market timing** - External factors may affect success
7. **Other** - Describe specific risks

**Follow-up:** "For each risk, what's your mitigation plan?"

---

## Phase 2: Exploring the Solution (3 Questions)

### Q6: User Journey

#### "Describe the key user journey. What does the user do step-by-step?"

Guide the user to create user stories:

**Format:** "As a {user type}, I want to {action} so I can {outcome}."

**Prompt for 3-5 stories:**

1. **Primary story** (P1) - The core action that defines the feature
2. **Secondary story** (P1/P2) - Supporting action that enhances the core
3. **Edge case story** (P2/P3) - Handles alternative paths or special cases

**Quality checks for each story:**

- [ ] Identifies specific user type (not generic "user")
- [ ] Describes concrete action (not vague "use feature")
- [ ] Explains value/outcome (the "so I can" part)
- [ ] Is independently valuable (can deliver alone)
- [ ] Is testable (can verify it works)

**Follow-up:** "What's the current experience for this journey? What are the pain points?"

---

### Q7: Design Principles

#### "What design principles should guide this solution?"

Help the user define 2-3 principles:

**Common trade-offs to consider:**

1. **Simplicity vs. Power** - "Keep it simple for [user type]" (Recommended for consumer-facing)
   - Example: Skip advanced filters in MVP, use smart defaults instead

2. **Speed vs. Accuracy** - "Optimize for speed of [action]"
   - Example: Show approximate results fast rather than perfect results slow

3. **Automation vs. Control** - "Automate [process] for [user type]"
   - Example: Auto-suggest rather than require manual input

4. **Broad vs. Deep** - "Focus on breadth of [capability]"
   - Example: Support many use cases simply rather than few deeply

5. **Custom principle** - Define your own trade-off

**For each principle, ask:**

- What trade-off does this resolve?
- Can you give an example of a decision this principle would guide?

---

### Q8: Solution Direction

#### "At a high level, how do you envision the solution?"

**For each major component, capture:**

| Current Problem | Proposed Improvement |
| --------------- | -------------------- |
| {current_issue} | {proposed_change}    |

**Options for solution approach:**

1. **New feature** - Build something that doesn't exist today (Recommended if problem is unaddressed)
2. **Enhancement** - Improve an existing feature or workflow
3. **Redesign** - Fundamentally rethink an existing experience
4. **Integration** - Connect existing capabilities in new ways
5. **Other** - Describe your approach

**Follow-up:** "Do you have any mockups, Figma links, or visual references?"

---

## Phase 3: Refining Scope (2 Questions)

### Q9: Scope Definition

#### "What's in scope for this project?"

**Walk through each dimension:**

**Platforms:**

1. Web only (Recommended for MVP)
2. Web + mobile web
3. Web + mobile web + native apps
4. All platforms

**Geographies:**

1. US only (Recommended for initial launch)
2. US + Canada
3. US + EU
4. Global

**User Types:**

1. All users of the target segment
2. Account owners only
3. Users with specific permissions
4. Gradual rollout (start with subset)

**Money Flows (if applicable):**

1. No money flow changes
2. Affects existing payment flows
3. New payment or credit flows
4. Affects payouts or invoicing

**Follow-up:** "What are you explicitly NOT doing? Why?"

---

### Q10: Edge Cases

#### "What unusual scenarios should we consider?"

**Common edge cases to review:**

1. **Empty states** - What happens when there's no data?
2. **Error states** - What happens when something fails?
3. **Permission boundaries** - What if user lacks access?
4. **Scale extremes** - What happens with very large or very small data?
5. **Concurrent actions** - What if multiple users act simultaneously?
6. **Migration** - What happens to existing data or users?
7. **Rollback** - What if we need to undo this?

**For each edge case, capture:**

- What scenario could occur?
- How should the system handle it?
- What's the expected user experience?

**Follow-up:** "Are there any other scenarios specific to your feature?"

---

## Question Flow Summary

| Phase              | #   | Topic              | Budget      |
| ------------------ | --- | ------------------ | ----------- |
| **1: Opportunity** | Q1  | Customer Problem   | 5 questions |
|                    | Q2  | Target Users       |             |
|                    | Q3  | Objectives         |             |
|                    | Q4  | Success Metrics    |             |
|                    | Q5  | Key Risks          |             |
| **2: Solution**    | Q6  | User Journey       | 3 questions |
|                    | Q7  | Design Principles  |             |
|                    | Q8  | Solution Direction |             |
| **3: Scope**       | Q9  | Scope Definition   | 2 questions |
|                    | Q10 | Edge Cases         |             |

Total: 10 questions

**Guidelines:**

- Present one question at a time
- Offer multiple-choice options with a recommended choice
- Allow free-form responses alongside options
- Summarize answers back to the user before moving to next phase
- Skip questions the user has already addressed in their initial description
