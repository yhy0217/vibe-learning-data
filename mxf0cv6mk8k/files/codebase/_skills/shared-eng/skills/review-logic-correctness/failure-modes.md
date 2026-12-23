# General checklist — failure-mode categories

Walk added / modified lines through this list. Most changes will hit
only a few entries; that's expected. This is the broader scan for bug
shapes that don't fit a single named-defect syntactic trigger
(see `defect-shapes.md` for those).

- **Off-by-one** — loop bounds, slice endpoints, pagination limits,
  zero-indexed vs one-indexed, inclusive vs exclusive ranges.
- **Null safety** — optional / nullable values used without a guard,
  `None` / `nil` / `undefined` returned from a function whose callers
  don't handle it, default values that hide a real `None`. For force-
  unwraps (`!!` / non-null assertions), apply the trace-the-write-path
  rule from the grounding check — declared nullability alone isn't a
  finding.
- **Boolean logic** — wrong operator (`&&` vs `||`, `==` vs `!=`),
  inverted condition, missing case in an if/else chain, precedence
  without parens, short-circuit order that skips a needed side effect.
- **Concurrency** — unsynchronized access to shared state, check-then-act
  without a lock, incorrect use of async primitives, race between
  completion and cancellation, missing `await`.
- **Edge cases** — empty collections, zero, negative numbers, single
  element, boundary values, unicode / multi-byte strings, extremely
  large inputs.
- **Contract mismatches** — assumptions about nullability, list length,
  field presence, numeric range, ordering, or uniqueness that the
  source contract (schema, type signature, docs) does not guarantee.
  The inverse is also a false positive: a looser declared contract
  (e.g. a nullable column) does not imply the runtime contract is
  loose — trace the writers before flagging.
- **Rollout / migration safety** — covered by the changed contract
  inventory in protocol step 4; don't re-flag general migration
  issues here. One false-positive guard worth keeping: do not
  confuse an ORM-hydrated `lateinit` field with a migration
  mismatch unless the changed code constructs that entity without
  the ORM.
- **Cross-file consistency** — covered by the counterpart inventory
  in protocol step 4; don't re-flag general consistency issues here.
- **Resource leaks** — opened without close / dispose / unlock on all
  paths (including exception paths); subscriptions not unsubscribed;
  timers not cleared.
- **Exception / error handling** — empty catch that drops the error,
  catch scope too wide, converting a specific error to a generic one,
  returning an error code the caller ignores, `try` with no `finally`
  around resource cleanup.
- **Type coercion / casting** — implicit int/float conversion, string
  parsing that silently returns zero on error, downcast without
  checking, JSON deserialization that accepts wrong types.
- **Shared mutable state** — mutating a parameter the caller still
  holds, returning an internal list / map reference, aliasing a shared
  default argument.
- **Missing match / switch arms** — real input values that fall through
  the default branch silently, dropping work or producing zeros.
- **Iterator invalidation** — mutating a collection while iterating
  it, indices changing under you after removes, concurrent modification.
- **Overflow / precision** — integer overflow on multiplication or
  addition, narrowing conversion, loss of precision in decimal math,
  summation order effects.
- **Floating-point equality** — direct `==` on floats, hash / set
  membership by float value, comparing NaN.
- **Async ordering** — awaiting the wrong promise, forgetting to
  await, `Promise.all` / `gather` when order matters, interleaving
  state mutations between awaits.
- **Timezone / locale / encoding** — naive datetimes crossing timezone
  boundaries, locale-dependent formatting or collation, byte length
  treated as character length, encoding assumed UTF-8.
- **Selection identity** — changed code that chooses "latest",
  "first", or "current" rows must still select the entity tied to the
  caller, job, request, tenant, or submission. Treat refactor framing
  as intent context, not proof that the carried-over predicate was
  correct. Example: a refactor preserving "latest by createdAt" is
  wrong when the job's own request ID is the stable selector. Cite the
  changed selector and the caller contract that names the stable
  identifier.
- **Semantic-changing refactor** — a rename, extract-method, or
  "simplification" that altered observable behavior **while the PR
  presents itself as a no-op or as a different change**. If the PR
  description or a commit message explicitly announces the behavior
  change, it is not this pattern — it's an intended change, and a
  finding belongs only if there is a specific unintended consequence
  (e.g. the intended fix ships ungated alongside a flag-gated
  change).
