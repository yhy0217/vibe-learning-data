---
name: kotlin-review
description: Use when writing, editing, or reviewing Kotlin code - ensures all changes follow Faire's Kotlin style guide and review checklist requirements before completion
paths:
  - "**"
metadata:
  id: bd10e452-e9ae-41d2-9f39-24a0679ed108
  version: 12
  product_area: SAMURAI
file_review_triggers:
  - "**/*.kt"
  - "**/*.kts"
---

<EXTREMELY-IMPORTANT>
This skill MUST be used when:
- Writing new Kotlin code (.kt files)
- Editing existing Kotlin code
- Reviewing Kotlin changes before committing
- User asks to review Kotlin code

The checklist is a reference for what _can_ matter, not a quota to fill. Only file
findings against real, substantive violations in the diff. "Looks good, no findings"
is a perfectly valid result on a clean PR — do not invent borderline findings to
prove you reviewed thoroughly.
</EXTREMELY-IMPORTANT>

# Kotlin Code Review Skill

## When This Skill Activates

Use this skill when:

1. Writing or editing any `.kt` file
2. User asks to review Kotlin code changes
3. Before creating commits/PRs with Kotlin changes
4. After implementing features in Kotlin

## Do Not Flag

A finding must point at a real bug, real correctness risk, or real readability problem.
Before filing any finding, answer these three questions:

1. Is there a concrete line in the diff that violates a specific checklist rule?
2. Can the author apply the proposed fix without rewriting unrelated callers or
   refactoring code outside the diff?
3. Will applying the fix prevent a bug, correctness risk, or compilation failure —
   or materially improve readability of the changed code?

If any answer is "no", skip the finding. If your own reasoning contains a "but" that
contradicts one of these answers (e.g., "but it's used externally", "but the enclosing
scope already bounds it"), fix the reasoning rather than file the finding.

The categories below cover the specific patterns this skill has historically
over-flagged.

### Redundant visibility modifiers

A member with default (public) visibility inside an `internal class` (or any narrower
scope) is already bounded by the enclosing scope's visibility — it cannot be called from
outside the module regardless of the modifier on the member. Adding `internal` to such a
member is cosmetic noise.

❌ Do not flag:

```kotlin
internal class Foo {
    fun bar() = ...   // already unreachable from outside the module
    val baz = ...     // already unreachable from outside the module
}
```

The "least specific types needed" checklist item is about **types** (e.g., `List<Int>`
vs `MutableList<Int>`), not about visibility modifiers.

### Findings whose proposed fix is not actionable as stated

A "this differs from its siblings" finding is only useful if the suggested fix can
actually be applied as written. Before filing a sibling-consistency finding, check:
can the author apply the proposed change without also rewriting call sites or other
unrelated code?

If the fix is "make this private" but the field has external set-sites that depend on
it being public, then "make it private" is not a fix — it is a refactor request. Either
specify the full refactor (and the concrete improvement it delivers — better
encapsulation, a missing setter helper that already exists for siblings, etc.), or drop
the finding.

Bare consistency is not a benefit on its own. If matching the siblings would just
swap one valid pattern for another with no concrete improvement, do not file the
finding.

### Style preferences without a real example

Each checklist item should produce a finding only when there is a concrete violation in
the diff. Do not invent a finding to justify having "checked" a category. An empty
category is fine.

### Things outside the diff

Do not flag pre-existing code unless the PR touches it. The author is not on the hook
to fix things they did not change.

### Validated request proto fields

Do not flag code solely because it treats a Wire proto field as semantically required
after validation. Faire proto fields stay optional for wire compatibility, but API
validation can require them before business logic runs.

Before filing a nullability finding on a proto field, trace whether the code path is
protected by validation annotations with enforcement, `requireRequestNotNull(...)`,
`requireRequest(...)`, or equivalent earlier branching. Flag only when the field can
actually be null on that path, validation is missing, or the code passes raw request
protos into the service layer instead of unpacking them. This only settles whether the
field can be null; a `!!` on it is still flagged under the `!!` rule, with
`requireRequestNotNull(...)` or `?:` as the fix.

## Mandatory Process

### Phase 1: Identify Files to Review

First, determine which Kotlin files to review:

```bash
# Check for modified Kotlin files
git status | grep "\.kt"

# Or if user specified files, use those
```

Read each file that will be reviewed.

### Phase 2: Create Review Checklist

Before reviewing code, read the bundled `kotlin-review-checklist.md` (in this skill
directory) and the "Do Not Flag" section above. You may use TodoWrite to track checklist
items while you scan, but the goal is to find real violations — not to produce an entry
for every item.

When writing or editing code, fix every checklist item that applies, including the
"Approve with comments" ones.

### Phase 3: Systematic Review

Scan the diff against the checklist categories. For each _real_ violation you find,
document it:

- File path and line number (e.g., `OrderService.kt:42`)
- Quote the problematic code
- Explain what's wrong (briefly — one or two sentences)
- Provide the correct alternative
- Reference the relevant style guide section only if non-obvious

For the "pre-defined extension functions" item specifically: when reviewing millis/`Long`
to `DateTime` conversions, flag non-extension forms like `DateTime(millis)` /
`millis.let(::DateTime)` and suggest `millis.toDateTime()`.

Re-check every finding against the "Do Not Flag" section before including it. If the
finding's own justification contains counterevidence, drop it.

#### When to Reference Style Guide Files

If you need clarification on a rule, read the relevant style guide file directly:

- `styleguide/codeorganization.md` - Layering (interface, service, and data fetching layers)
- `styleguide/kotlin/code-structure.md` - Class organization, imports
- `styleguide/kotlin/collections.md` - Collection operations, sequences
- `styleguide/kotlin/control-flow.md` - if/when/loops, complex boolean expressions
- `styleguide/kotlin/formatting.md` - Code formatting rules
- `styleguide/kotlin/functions-and-lambdas.md` - Function style, lambdas
- `styleguide/kotlin/hibernate.md` - Entity initialization, factories, editing entities
- `styleguide/kotlin/jobs-and-handlers.md` - Job and handler files, naming, flag placement, DLQ redrive
- `styleguide/kotlin/language-basics.md` - Nullability, default and named arguments
- `styleguide/kotlin/naming.md` - Naming conventions, including job queue names
- `styleguide/kotlin/scope-functions.md` - let/apply/run/with/also
- `styleguide/kotlin/types.md` - Type usage, Pair and Triple, casting

### Phase 4: Provide Summary

Provide:

1. **Required Changes** (blocking issues), if any:

   - List each violation with file:line
   - Explain why it must be fixed
   - Show correct code example

2. **Recommended Improvements** (non-blocking), if any:

   - List each issue with file:line
   - Explain the benefit of fixing
   - Show before/after examples

If neither category has entries, say so plainly. Do not pad with marginal findings.

## Examples of Issues to Catch

### Required Change Example

```kotlin
// ❌ REQUIRED FIX: Non-private top-level function pollutes namespace
fun calculateTotal(items: List<Item>) = items.sumOf { it.price }

// ✅ CORRECT: Extension function or private top-level
private fun calculateTotal(items: List<Item>) = items.sumOf { it.price }
// OR
fun List<Item>.calculateTotal() = sumOf { it.price }
```

```kotlin
// ❌ REQUIRED FIX: Companion objects are for sharing values, not hiding them
class OrderService {
    private companion object {
        private val logger = Logger.getLogger(ProductArea.ORDERS)
        private const val MAX_ITEMS = 50
    }
}

// ✅ CORRECT: Private values as top-level declarations; companion only for values used elsewhere
private val logger = Logger.getLogger(ProductArea.ORDERS)
private const val MAX_ITEMS = 50

class OrderService {
    companion object {
        const val DEFAULT_PAGE_SIZE = 20 // referenced from other files
    }
}
```

### Recommended Improvement Example

```kotlin
// ⚠️ RECOMMEND: Replace custom logic with stdlib
fun findFirstActive(users: List<User>): User? {
    for (user in users) {
        if (user.isActive) return user
    }
    return null
}

// ✅ BETTER: Use stdlib function
fun findFirstActive(users: List<User>): User? = users.find { it.isActive }
```

```kotlin
// ⚠️ RECOMMEND: Expression body that doesn't fit, wrapped after `=`
fun isBoundPillKey(pillKey: String): Boolean =
    pillKey.length <= MAX_PILL_KEY_LENGTH && BOUND_PILL_KEY_PATTERN.matches(pillKey)

// ✅ BETTER: Block body
fun isBoundPillKey(pillKey: String): Boolean {
    return pillKey.length <= MAX_PILL_KEY_LENGTH && BOUND_PILL_KEY_PATTERN.matches(pillKey)
}
```

```kotlin
// ⚠️ RECOMMEND: Long literal split with `+`
description = "Pill-binding Dynamo loads that threw during lookup; the call still returns an " +
    "empty/partial map, distinct from legitimate key-not-found misses.",

// ✅ BETTER: Multi-line raw string
description = """
    Pill-binding Dynamo loads that threw during lookup; the call still returns an
    empty/partial map, distinct from legitimate key-not-found misses.
""".trimIndent(),
```

```kotlin
// ⚠️ RECOMMEND: Lambda for a constant message
logger.warn(e) { "Pill-binding lookup failed" }

// ✅ BETTER: Plain overload
logger.warn(e, "Pill-binding lookup failed")
```

## Anti-Patterns to Avoid When Using This Skill

1. **Don't invent findings to fill the checklist** - An empty category is fine. Only file
   findings on real, concrete violations in the diff.
2. **Don't ignore counterevidence in your own reasoning** - If your justification for a
   finding contains a "but the enclosing scope already bounds it" clause, the finding is
   wrong. Drop it.
3. **Don't flag pure cosmetic noise** - Redundant visibility modifiers, sibling-consistency
   findings whose proposed fix would silently require refactoring unrelated callers, and
   other zero-impact "fixes" should not be filed. See the "Do Not Flag" section.
4. **Don't flag pre-existing code** - Scope findings to what the PR actually changes.
5. **Don't reference style guide from memory** - Read the actual files when needed.

## Success Criteria

You have successfully completed this skill when:

- [ ] The diff has been read against the checklist categories
- [ ] Real violations are reported with file:line and a concrete fix
- [ ] No findings have been invented to round out coverage
- [ ] No findings violate the "Do Not Flag" rules

## Remember

**Evidence before assertions:** Actually scan the code against each checklist item. Don't assume you'll remember everything.
