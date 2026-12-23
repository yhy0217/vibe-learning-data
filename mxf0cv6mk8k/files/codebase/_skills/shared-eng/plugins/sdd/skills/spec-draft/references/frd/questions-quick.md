# Quick Change FRD Questions

Lighter discovery for `quick_change` FRDs. Ask at most 1-3 questions and skip any answer already covered in the context files or validated summary.

---

## Q1: Scope boundary

**Question:** "Should this stay the smallest safe fix, or do you want the broader root-cause fix?"

**Purpose:** Confirm whether the FRD should stay tightly scoped or intentionally widen.

**When to ask:** Always, unless the validated summary already states the scope boundary explicitly.

---

## Q2: Ambiguous behavior (conditional)

**Question:** "What should happen in [ambiguous state]?"

**Purpose:** Resolve edge cases where the expected behavior is not clear from the bug report or context.

**When to ask:** Only when a genuine ambiguity exists in the requirements. Skip if the behavior is obvious from the context.
