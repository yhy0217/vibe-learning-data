---
name: yawn-queries-migration
description: >
  Migrate Hibernate Criteria API queries to Yawn type-safe queries. Use when (1) migrating
  `createCriteria<Db*>()` or `session.createCriteria(...)` calls to `createYawnCriteria`;
  (2) converting projections, joins, subqueries, ordering, pagination, or backfills to Yawn;
  (3) reviewing a Yawn migration PR; (4) cleaning up post-migration code, such as
  `withBrandToken` to `addEqBrandToken` or `applyProjection` to `createYawnProjectedCriteria`.
paths:
  - "**/*Queries.kt"
  - "**/*Backfill.kt"
  - "**/src/main/**/Db*.kt"
  - "**/src/main/**/Backfill*.kt"
metadata:
  id: a2c1f3d8-7e9b-4a5c-b6d2-9f0e8c3a1b7d
  version: 8
  product_area: DATABASE
---

# Yawn Queries Migration

This skill covers translating legacy Hibernate Criteria queries to Yawn, Faire's type-safe
wrapper over Hibernate. For the Yawn API itself (restrictions, joins, projections, subqueries,
pagination, nullability), load the `yawn` skill alongside this one.

Before your first migration, read `.agent-profiles/resources/yawn_summary.md` and
`.cursor/rules/generated/frameworks/yawn.mdc`. The migration agent profile at `.agent-profiles/agents/yawn_migration_agent.yaml` covers further edge cases.

## Critical Rules

1. **Never change behavior.** The query logic, results, and side effects must stay identical. Prove
   it with tests that pass before and after the change. If a change is deliberate (for example,
   aligning with a reference implementation), call it out in the PR. Unrelated cleanups, such as
   removing a constant, an unused parameter, or a redundant join, go in a separate PR.
2. **Preserve code structure.** Keep method signatures, helpers, and class hierarchy so reviewers
   can verify the change side by side. A shared helper whose returned `TypedCriteria` callers
   extend gets a Yawn version next to it; see
   [hard cases](references/hard-cases.md#helpers-returning-typedcriteria-across-modules).
3. **Use pluralized names** for the table lambda parameter and join variables:
   `{ brandOrders -> ... }`, `val retailers = join(orders.retailer)`.
4. **Never pass empty lambdas.** Without criteria, call `session.createYawnCriteria(DbBookTable)`.
5. **Replace `applyIf`/`applyIfNotNull`/`?.let` with `if`.** The Yawn lambda is plain Kotlin, so
   they are not needed.
6. **Preserve query hints and `withoutIndexChecking` calls.** Yawn does not change indexing.
7. **Enforce non-null in the query, not with `!!`.** `addIsNotNull` returns a non-null column def;
   project through it. See
   [nullable columns](references/hard-cases.md#nullable-columns-in-projections-and-group-bys).
8. **Never use `asTypedCriteria()` or `@Suppress`.** If a site cannot be migrated cleanly, stop
   and flag it (see [hard cases](references/hard-cases.md#hibernate-features-without-a-direct-yawn-call)).

## Workflow

### 1. Find the legacy sites

Search the target file or module for `createCriteria<DbFoo>()` and
`session.createCriteria(DbFoo::class.java)`. `setMappedProjection`, `Projections.*`,
`DetachedCriteria`, `Subqueries`, and returned `TypedCriteria` indicate more complex sites.

### 2. Find the reference implementation

During service extraction, a monolith query often has a counterpart that defines the intended
behavior. Before editing, look for:

- other implementations of the caller's interface, most often the per-service implementations of
  a shared `:core` calculator's nested `DataLoader` interface (for example a `Backend*DataLoader`
  and its service-side counterpart);
- a same-named query in a service module (`layout/`, `catalogs/`, ...);
- existing tests for either one.

Compare filters and null handling with the legacy query. If they differ, do not silently pick
one: keep the legacy behavior and call out the difference, or align with the reference as an
explicit behavior change. A counterpart can itself still be on legacy criteria, so check before
copying it. When the caller is a `DataLoader` implementation, also read
`.agents/skills/service-extraction/references/shared-dataloaders.md` before editing.

### 3. Check test coverage

Before editing, find the tests that exercise each query you will migrate: tests of the queries
object first, then tests of its callers (search for the method name).

A test covers a query only if it would fail when the query returns different results: it seeds
rows that each filter should exclude, and for projections and group-bys it asserts the returned
values, including rows whose projected or grouped columns are null.

If a query has no such test, add one against the legacy query and confirm it passes before
migrating, then run it unchanged afterwards. A queries object is usually covered by a component
test; read `.agents/skills/kotlin-testing/SKILL.md` to choose the level. Put these tests in a
commit ahead of the migration so reviewers can see them pass on the legacy code.

### 4. Classify each site

| Site                                                            | Where to look                                                                                                         |
| --------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------- |
| Plain filters, joins, column projections, ordering, pagination  | [Quick reference](#quick-reference), [patterns](references/patterns.md)                                               |
| `setMappedProjection` into a data class                         | [Data class projections](references/patterns.md#data-class-projections). Do these first: they need a codegen rebuild. |
| Helper returning `TypedCriteria` that callers extend            | [Hard cases](references/hard-cases.md#helpers-returning-typedcriteria-across-modules)                                 |
| Grouping or projecting nullable columns                         | [Hard cases](references/hard-cases.md#nullable-columns-in-projections-and-group-bys)                                  |
| Backfill                                                        | [Backfills](references/backfills.md)                                                                                  |
| Query hints, subqueries, raw SQL, result transformers, `HAVING` | [Hard cases](references/hard-cases.md#hibernate-features-without-a-direct-yawn-call)                                  |

### 5. Translate

Use the quick reference below for one-line mappings and `references/patterns.md` for worked
examples.

### 6. Clean up

1. Remove unused imports (`createCriteria`, `applyIf`, `applyIfNotNull`, `Projections`,
   `Restrictions`, `DetachedCriteria`, `Order`, `withBrandToken`/`withRetailerToken`) and add the
   Yawn ones (see the import cheatsheet in `references/migration-reference.md`).
2. Remove `BanLegacyTypedCriteriaQueries` detekt baseline entries for migrated queries, and update
   `DoNotUseWithoutIndexChecking` entries whose text references the old query code.
3. Scan for empty lambdas (`{ }` or `{ tableName -> }`) and replace them with the no-lambda form.

### 7. Validate

- Run the tests from step 3 without changing them. If one has to change, the migration changed
  behavior: fix it, or call it out as deliberate and assert the new behavior.
- Run lint and tests for the changed modules through the repo's standard workflow.
- Fix detekt findings: rename `it` for `MultilineLambdaItParameter`, update baseline text for
  `DoNotUseWithoutIndexChecking`, and remove baseline entries for `BanLegacyTypedCriteriaQueries`.
  Re-run once more, since some findings are auto-fixed.
- Walk the PR checklist in `references/migration-reference.md`.

## Quick Reference

| Legacy Hibernate                                     | Yawn Equivalent                                                                                  |
| ---------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| `session.createCriteria<DbFoo>()`                    | `session.createYawnCriteria(DbFooTable)`                                                         |
| `.addEq("fieldName", value)`                         | `addEq(foos.fieldName, value)`                                                                   |
| `.createAlias("rel", "r")` then `.addEq("r.col", v)` | `val rels = join(foos.rel)` then `addEq(rels.col, v)`                                            |
| `.addEq("rel.id", id)` (join-column/ID only)         | `addEq(foos.rel.foreignKey, id)`; see [foreignKey](references/patterns.md#foreignkey-is-id-only) |
| `.setProjection<T>(Projections.property("col"))`     | `session.createYawnProjectedCriteria(DbFooTable) { project(foos.col) }`                          |
| `.setMappedProjection<MyData>(...)`                  | `@YawnProjection data class` + `project(MyDataProjection.create(...))`                           |
| `.projectionProperty<T>("col")`                      | `session.createYawnProjectedCriteria(...) { project(foos.col) }`                                 |
| `.applyProjection { it.col }`                        | `session.createYawnProjectedCriteria(...) { project(foos.col) }`                                 |
| `Projections.sum("col")`                             | `project(YawnProjections.sum(foos.col))`                                                         |
| `Projections.distinct(Projections.property("col"))`  | `session.createYawnProjectedCriteria(...) { project(foos.col) }.distinct()`                      |
| `.maxValueOf<Long>("col")`                           | `.maxBy { col }` on the criteria builder                                                         |
| `.minBy("col")`                                      | `.minBy { col }`                                                                                 |
| `.applyIf(cond) { ... }`                             | `if (cond) { ... }`                                                                              |
| `.applyIfNotNull(v) { ... }`                         | `if (v != null) { ... }`                                                                         |
| `?.let { ... }` (inside criteria)                    | `if (x != null) { ... }`                                                                         |
| `.createAlias(...)` needed only by several `if`s     | `val rels by lazy { join(foos.rel) }` plus flat `if`s                                            |
| `pageNumber = n, pageSize = size`                    | `page = PageNumber.oneIndexed(n) / size` or `zeroIndexed`, as legacy; never `Page(...)`          |
| `.orderAsc("col")` / `.orderDesc("col")`             | `orderAsc(foos.col)` / `orderDesc(foos.col)`                                                     |
| `.fetchMode("rel", FetchMode.JOIN)`                  | `join(foos.rel, JoinType.LEFT_OUTER_JOIN)` (not assigned to a val)                               |
| `.withBrandToken(token) { brand }`                   | `addEqBrandToken(foos.brand, token)`                                                             |
| `.withRetailerToken(token) { retailer }`             | `addEqRetailerToken(foos.retailer, token)`                                                       |
| `.addQueryHint("...")`                               | `.addQueryHint("...")` on the Yawn builder                                                       |
| `EntityBackfill<Db*>`                                | `YawnBackfill<Db*>`; see [backfills](references/backfills.md)                                    |
| `Order.asc("col")`                                   | `YawnQueryOrder.asc(col)`                                                                        |

## Common Pitfalls

- **`.foreignKey` is only the FK column (almost always `id`).** Filtering on any other column of
  the related entity, such as its `token`, needs a join or a token helper.
  [Details](references/patterns.md#foreignkey-is-id-only).
- **Grouping by a nullable column emits a null-key row.** When the consumer needs non-null values,
  filter with `addIsNotNull` and group by the def it returns.
  [Details](references/hard-cases.md#nullable-columns-in-projections-and-group-bys).
- **A returned `TypedCriteria` hides part of the query in its callers.** Keep a shared helper by
  adding a Yawn version; if you fold it into concrete methods instead, compare the full combined
  query. [Details](references/hard-cases.md#helpers-returning-typedcriteria-across-modules).
- **Correlated subqueries need a Yawn outer query.** Migrate the outer query and its subqueries
  together. [Details](references/hard-cases.md#hibernate-features-without-a-direct-yawn-call).
- **Loading full entities to read a few fields.** Project the columns instead.
  [Details](references/patterns.md#column-projections).

## Reference Material

- `references/patterns.md`: worked before/after examples for each translation.
- `references/hard-cases.md`: cross-module helpers, nullable projections, and Hibernate features
  without a direct Yawn call.
- `references/backfills.md`: migrating backfill base classes.
- `references/migration-reference.md`: table def naming, import cheatsheet, PR checklist, and
  reference PRs.
