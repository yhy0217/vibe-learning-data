---
name: kotlin-queries
description: Use when writing, reviewing, or refactoring code that queries the database. Ensures queries are encapsulated in *Queries object classes following Faire conventions. Covers base class selection, Yawn criteria usage, pagination, and file placement.
paths:
  - "**"
metadata:
  id: 68e8a8b9-bd72-4605-a314-4bed0d8672f2
  version: 6
  product_area: DATABASE
---

# Kotlin Queries

All database queries must be encapsulated in dedicated `*Queries` object classes.
Inline queries in managers, services, or actions are not acceptable.

## Critical Rules

- **`object` classes only** -- no constructor injection, no `@Inject`, no `@Singleton`
- **Read-only** -- accept `ReadSession`, never `WriteSession`. Never create, update, or delete entities.
- **No business logic** -- no hardcoded dates, no session data. Pass all values as parameters.
- **No caching** -- caches belong in the service layer.
- **No side effects** -- no notifications, no job publishing, no external calls.
- **Limit results** -- prefer `maxResults` (or pagination) on list queries whose result set isn't naturally bounded.
- **Filter and limit in the query** -- push predicates, `maxResults(1)` and existence checks into Yawn; don't load rows
  to `filter`/`singleOrNull`/`count` them in Kotlin.
- **Use Yawn criteria** -- always use `createYawnCriteria` / `createYawnProjectedCriteria`. See the
  `yawn` skill for full Yawn API reference (restrictions, joins, projections, subqueries, etc.).

## Base Class Selection

| Base class                                  | When to use                                                                            |
| ------------------------------------------- | -------------------------------------------------------------------------------------- |
| `EntityWithTokenQueries<Entity, TokenType>` | Entity has a token PK (most common). Gives you `findByToken`, `findByTokens` for free. |
| `EntityQueries<Entity>`                     | Entity without a token PK. Gives you `findById`, `findByIds`.                          |
| Standalone `object`                         | Only when entity doesn't fit either base, or queries span multiple entities.           |

**Important**: When the entity has a token PK, **do not implement your own `findByToken`, `findByTokenOrNull`, or related token lookup methods**. Extending `EntityWithTokenQueries` provides these methods automatically: `findByToken`, `findByTokenOrNull`, `findByTokens`, `findAllByTokens`, `findByTokenForUpdate`, `findByTokenOrNullForUpdate`, `findByTokensForUpdate`, `existsWithToken`, `filterExistingTokens`, `findIdByToken`, `findIdsByTokens`, `findTokenById`, and more.

## Naming Conventions

- Class: `{EntityName}Queries` (e.g., `BrandStoryQueries`, `CartItemQueries`)
- Methods: `findBy*`, `singleOrNullBy*`, `countBy*`, `existsBy*`

## File Placement

- Place alongside the `DbEntity` in the persistence module (e.g., `brand-stories-persistence`)
- For queries shared across projects, prefer an `-api` project over `persistence`

## Template

```kotlin
package com.faire.example

import com.faire.common.Token
import com.faire.common.TokenType.EXAMPLE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ExampleQueries :
    EntityWithTokenQueries<DbExample, EXAMPLE>(DbExample::class.java) {

    fun findByOwnerToken(
        session: ReadSession,
        ownerToken: Token<OWNER>,
    ): List<DbExample> {
        return session.createYawnCriteria(DbExampleTable) { examples ->
            addEq(examples.ownerToken, ownerToken)
        }.list()
    }
}
```

## Pagination

Use Yawn's built-in `Page` model and `listPaginated` / `listPaginatedWithTotalResults` methods.
These handle offset calculation, ordering, and result wrapping automatically:

```kotlin
fun findByOwnerToken(
    session: ReadSession,
    ownerToken: Token<OWNER>,
    page: Page,
): PaginationResult<DbExample> {
    return session.createYawnCriteria(DbExampleTable) { examples ->
        addEq(examples.ownerToken, ownerToken)
    }.listPaginatedWithTotalResults(
        page = page,
        orders = listOf { YawnQueryOrder.desc(createdAt) },
        uniqueColumn = { token },
    )
}
```

Create a `Page` from a page number and size: `PageNumber.starting() / 20` for the first page, or
`PageNumber.zeroIndexed(index) / 20` / `PageNumber.oneIndexed(index) / 20` for an index coming
from a variable. The `PaginationResult` returned contains `results`,
`totalResults`, and `hasNext()`.

For batch processing all rows, use `doPaginated`:

```kotlin
session.createYawnCriteria(DbExampleTable) { examples ->
    addEq(examples.active, true)
}.doPaginated(pageSize = 100, orders = listOf { YawnQueryOrder.asc(token) }) { batch ->
    batch.forEach { process(it) }
}
```

### When to use cursor-based pagination instead

Cursor-based pagination avoids the performance issues of high offsets (the database still scans
skipped rows with offset). Use it when paginating over large, growing datasets where users page
deep into results — e.g., an activity feed ordered by `createdAt`. See the `yawn` skill for
the cursor pattern using `addOr` with a tiebreaker.

## Common Patterns

Name query methods by what they return. The Yawn terminal method and the query function name
follow different conventions:

| Query function name | Yawn terminal        | Returns   |
| ------------------- | -------------------- | --------- |
| `findBy*`           | `.list()`            | `List<T>` |
| `singleOrNullBy*`   | `.uniqueResult()`    | `T?`      |
| `existsBy*`         | `.exists()`          | `Boolean` |
| `countBy*`          | projected `.count()` | `Long`    |

`.uniqueResult()` throws `NonUniqueResultException` if more than one row matches. Use it only when
a primary or unique key on the filtered columns guarantees one row; otherwise use `findBy*` or
`.first()` with an explicit order.

See the `yawn` skill for the full API reference on restrictions, terminals, projections, and joins.

## Access-Scoped Query Classes

For resources with different access levels, create **separate query classes per access pattern**
rather than a single class with branching logic. This makes access control structural — a future
developer can only call the query class appropriate for their context.

```kotlin
// PublicProductQueries — only PUBLISHED products, no caller identity needed
object PublicProductQueries : EntityWithTokenQueries<DbProduct, PRODUCT>(...) {
    fun findByToken(session: ReadSession, token: Token<PRODUCT>): DbProduct {
        return session.createYawnCriteria(DbProductTable) { p ->
            addEq(p.lifecycleState, PUBLISHED)
            addEq(p.token, token)
        }.uniqueResult()
    }
}

// BrandProductQueries — all lifecycle states, scoped to the requesting brand
object BrandProductQueries : EntityWithTokenQueries<DbProduct, PRODUCT>(...) {
    fun findForBrandByToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        token: Token<PRODUCT>,
    ): DbProduct {
        return session.createYawnCriteria(DbProductTable) { p ->
            addIn(p.lifecycleState, listOf(DRAFT, PUBLISHED, UNPUBLISHED))
            addEq(p.brandToken, brandToken)
            addEq(p.token, token)
        }.uniqueResult()
    }
}

// AdminProductQueries — unrestricted, for admin endpoints only
object AdminProductQueries : EntityWithTokenQueries<DbProduct, PRODUCT>(...) {
    fun findByToken(session: ReadSession, token: Token<PRODUCT>): DbProduct {
        return session.createYawnCriteria(DbProductTable) { p ->
            addEq(p.token, token)
        }.uniqueResult()
    }
}
```

Inject only the query class that matches the access level of the API class using it. See the
`endpoints` skill for guidance on structuring customer-facing vs. admin endpoints.

## Checking Query Plans

When you write or change a query, check its plan with the engine's `EXPLAIN` (MySQL or CockroachDB) against
realistically sized seed data, after refreshing table statistics (`ANALYZE TABLE` on MySQL, `CREATE STATISTICS` on
CockroachDB); a handful of rows makes the plan meaningless. The default unindexed-query checkers
(`MySqlUnindexedQueryChecker`, `CockroachUnindexedQueryChecker`) only catch full scans on the test's own data. On
MySQL, `MySqlQueryPlanProbe` (`com.faire.test.mysql`, in `backend/backend-component-test-infrastructure` test
fixtures; install `MySqlQueryPlanProbeModule`) captures the SQL and runs `EXPLAIN` on it in a component test.

## Review Checklist

When reviewing code that touches database queries:

- [ ] Query lives in a `*Queries` object class, not inline in a manager/service/action
- [ ] Accepts `ReadSession`, not `WriteSession` or `TypedSession`
- [ ] No injected dependencies
- [ ] No business logic (dates, thresholds, etc. passed as parameters)
- [ ] Uses `createYawnCriteria` / `createYawnProjectedCriteria` (see `yawn` skill)
- [ ] List queries that aren't naturally bounded have `maxResults` or pagination
- [ ] Method name clearly describes the query (`findBy*`, `singleOrNullBy*`)
- [ ] `.uniqueResult()` is backed by a primary or unique key on the filtered columns
- [ ] New or changed queries filter and order on indexed columns, judged from the entity's indexes and migrations.
      Don't run `EXPLAIN` while reviewing; when the index choice is unclear, ask the author for plan evidence (see
      [Checking Query Plans](#checking-query-plans))
- [ ] Callers don't run the query once per element of a list (N+1); batch it, or use a projection (see `yawn`)
