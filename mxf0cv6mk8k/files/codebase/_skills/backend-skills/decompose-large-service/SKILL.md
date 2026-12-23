---
name: decompose-large-service
description: >
  Break a large service into smaller domain services across several PRs.
  Organize by domain, not by caller (Admin, mobile, portal, etc.). Prefer an
  existing class when it already does the job and is not too large; otherwise
  create a focused new class. Use when the user asks to break apart, decompose,
  or delete a large service; extract methods from a Real* or caller-specific
  class; decide where a method should live; or split a class with a huge
  constructor. Prefer this skill whenever the work spans more than one PR.
disable-model-invocation: true
metadata:
  id: a1dcada1-e3a4-40ab-b143-be6f5d5e4150
  version: 18
  product_area: AI_TOOLS
---

# Decompose a large service

Split a large service across several PRs.

**Put each method on an existing class that already does that job — unless that
class is already too large. Prefer a new focused class over growing another
oversized one. Name classes by domain, not by who calls them (Admin, mobile,
portal, etc.).**

Worked example: `references/admin-brand-service-example.md`.

## Where should each method go?

For every method:

1. Look for an existing class that already does this job.
   Good fits:
   - the opposite of a method already there (delete next to create)
   - a short method that mostly calls something already there
   - methods that use the same lock, event, or state change
2. If that class fits and is not already huge → **add the method there**.
3. If nearby classes do a related but different job, or the best candidate is
   already huge → **create a focused new class**. Write down why you rejected
   each nearby option.
4. Weak reasons to invent a new class: “also touches money”, “also called from
   the same Admin / mobile / portal API”, “shares a dependency”.

### Related but different (do not merge these)

| Method                             | Nearby class                              | Why not               |
| ---------------------------------- | ----------------------------------------- | --------------------- |
| Admin force-edit of shipping cost  | Portal shipping-cost request/approve flow | Different process     |
| Manual commission cut after payout | Commission rate setup                     | Different lifecycle   |
| Cover unpaid invoices              | Brand payout (money out) service          | Money in vs money out |
| Manual approve/reject              | Fulfillment state transitions             | Different process     |

## Rules

1. **Reuse first — but not into another oversized class.** Prefer a new focused
   class over growing one that is already huge.
2. **Name by domain, not by caller.** Prefer `BrandOrderShippingCostService`,
   not `AdminBrandOrdersShippingService` (same for `Mobile*` / `Portal*`).
3. **One domain per PR.** Do not ship “all the money methods” together.
4. **Interface + Real only to break a dependency cycle**, or when an existing
   `-api` interface already requires it. Otherwise use a plain
   `@Singleton internal class`. Do not add an `-api` interface just because
   another module calls the class. Bind api interfaces in the owning Guice module.
5. **Move the method, update every caller, bind if needed.** Do not leave the
   old class calling the new one as a temporary hand-off. Delete the original
   interface, Real, and Guice binding in the last PR. Grep must show zero
   references.
6. **Preserve observable behavior.** When moving or splitting methods, keep the
   same outcomes as before — including validations that ran before optional
   branches. Do not drop an unconditional lookup, capability check, or
   mutual-exclusion guard just because each optional parameter now calls its
   own helper.

## Workflow

### 1. Inventory

1. List every public method on the interface and `Real*` class.
2. Find all production callers and which methods each uses.
3. For each method, choose existing vs new. Note rejected nearby options and why.
4. Delete dead code (zero callers). Methods only used inside the same class →
   remove from the interface and make `private`.

### 2. Plan PRs

Write a short plan before coding:

| PR                                                 | What lands                                                                                                                                                                                     |
| -------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Prep                                               | Delete dead code; make helpers `private`; move methods into existing classes                                                                                                                   |
| Domain extracts                                    | One new class (or small group) per PR, only when no existing home fits                                                                                                                         |
| Methods with several unrelated optional parameters | Example: approve, due date, and issue window in one `update…` method. Do not move that method as a whole. After the domain classes exist, change the API so each parameter calls its own class |
| Final                                              | Move remaining reads; delete the original interface, Real, and binding                                                                                                                         |

Order:

- Prep first; delete last.
- If PR B needs helpers that land in PR A, land A first.
- After prep, independent domains can go in any order. Prefer moving into
  existing classes first.
- Create branches from updated `origin/green`.

### 3. Execute each PR

1. Add to an existing class, or create a new one only after rejecting reuse.
2. Move the methods and the private helpers they need. Drop unused constructor
   dependencies from the source class.
3. Keep `ReadSession` / `WriteSession` as the **first** parameter on any method
   whose signature includes a `DbEntity` (Detekt
   `MustHaveTypedSessionWithDbEntity`). Keep the session even if the method only
   reads fields already loaded, or calls code that opens its own session. Prefer
   passing the session into helpers over opening a new one.
4. Update every caller; remove the methods from the source interface/class.
5. Bind new api interfaces. Plain `@Inject` classes need no bind.
6. Compile the touched modules. Commit, push, open a draft PR.

Do not leave the old class as a pass-through to the new one.

### 4. Final delete PR

1. Move remaining methods (usually reads) to their last home.
2. Update remaining API constructor parameters.
3. Delete the original interface, Real, and Guice binding.
4. Repo-wide grep: zero hits for the deleted class names.
5. Fix tests that injected the original class.

## Anti-patterns

| Do not                                                                                                            | Do instead                                                     |
| ----------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------- |
| Create a new class for the opposite of, or a thin call into, a method that already has a good home                | Add it to that existing class                                  |
| Keep adding to an already-huge class to avoid creating a new one                                                  | Create a focused new class                                     |
| Name classes after callers (Admin, mobile, portal, API)                                                           | Name after the domain                                          |
| Group methods because they all touch money or share a dependency                                                  | Group by the same job                                          |
| Put a different process on a nearby class that only shares a noun                                                 | New class when the process differs                             |
| Move one `update…` method that packs several unrelated optional parameters into a new class                       | Change the API so each parameter calls its own domain class    |
| Drop shared preconditions when splitting an `update…` with several optional parameters into per-parameter helpers | Keep shared lookups/guards at the entry point before branching |
| Add admin force-override paths onto a portal request/approve class                                                | Separate classes when the process differs                      |
| Add an `-api` interface only because another module calls the class                                               | Split interface/impl only to avoid dependency cycles           |
