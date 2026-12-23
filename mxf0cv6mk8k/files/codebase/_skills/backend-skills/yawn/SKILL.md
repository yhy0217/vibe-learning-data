---
name: yawn
description: >
  How to write type-safe database queries using Yawn, Faire's Hibernate wrapper. Use this skill
  whenever writing or modifying any database query — all new queries must use Yawn. Covers
  createYawnCriteria, createYawnProjectedCriteria, query restrictions, joins, projections,
  subqueries, and aggregations. Also use when you see legacy createCriteria calls and need to
  understand the Yawn equivalent. Applies any time code touches ReadSession query building,
  YawnRestrictions, YawnProjections, @YawnProjection data classes, or TypeSafeCriteriaBuilder.
paths:
  - "**/*Queries.kt"
  - "**/*Backfill.kt"
  - "**/src/main/**/Db*.kt"
metadata:
  id: 7c9591ce-025e-4617-92b0-d6014bf560a8
  version: 10
  product_area: DATABASE
file_review_triggers:
  - "**/*Queries.kt"
content_review_triggers:
  - "createYawnCriteria"
  - "createYawnProjectedCriteria"
  - "YawnRestrictions"
  - "YawnProjections"
---

# Yawn: Type-Safe Database Queries

Yawn is Faire's type-safe wrapper over Hibernate. It replaces string-based column references with
compile-time-checked column accessors, giving you IDE completion, refactoring support, and
eliminating an entire class of runtime errors.

Every `DbEntity` annotated with `@YawnEntity` gets a generated table reference (e.g.,
`DbPayment` -> `DbPaymentTable`) that provides typed column accessors. You use these table
references to build queries.

## Project Setup

To use Yawn in a module, enable the Yawn KSP processor and rebuild to generate table definitions:

1. Set `yawn = "processor"` on the module's `kt_jvm_library_with_faire_plugins` target in
   `BUILD.bazel`, and on its `src/testFixtures` target too if fixtures declare entities:

   ```python
   kt_jvm_library_with_faire_plugins(
       name = "my_module",
       yawn = "processor",
       deps = [...],
   )
   ```

   `bazel/kotlin/kotlin_plugins.bzl` lists the other variants (`entity_processor`,
   `entity_processor_minimal`).

2. Run code generation to produce the `*Table` classes:

   ```bash
   bazel build //your-project/...
   ```

   This triggers KSP, which scans for `@YawnEntity` annotations and generates table definitions
   (e.g., `DbPaymentTable`). You must rebuild after adding `@YawnEntity` to a new entity or
   after adding `@YawnProjection` to a new data class.

If the table definition doesn't resolve after enabling the processor, rebuild the module.

## Always use Yawn for new queries

All new database queries must use Yawn (`createYawnCriteria` / `createYawnProjectedCriteria`),
even if the surrounding code still uses the legacy `createCriteria` API. The codebase is in the
process of migrating to Yawn and some files still contain old-style queries — do not copy their
patterns. The legacy API uses string-based column names (`addEq("brandToken", value)`) and
untyped criteria builders. If you see `session.createCriteria<DbFoo>()` with string column
names, that's the old way. New code always uses the Yawn equivalents shown in this skill.

A detekt rule (`BanLegacyTypedCriteriaQueries`) enforces this — legacy criteria
in new code will fail CI. The same rule bans the deprecated `asTypedCriteria()` escape hatch, so
use the Yawn builder's terminal operations instead of converting back to a `TypedCriteria`.

## Basic Queries

Create a query by calling `createYawnCriteria` on a `ReadSession`, passing the generated table
reference and a lambda that builds the filter:

```kotlin
session.createYawnCriteria(DbPaymentTable) { payments ->
    addEq(payments.state, Payment.State.PENDING)
    addEq(payments.processor, PaymentProcessor.STRIPE)
}.list()
```

The lambda receiver is a `TypeSafeCriteriaBuilder` and the lambda parameter (`payments` above)
is the table definition that provides column accessors. All filtering, ordering, and joining
happens inside this lambda.

## Restrictions

These methods are available inside the criteria lambda:

| Method                         | SQL equivalent        |
| ------------------------------ | --------------------- |
| `addEq(col, value)`            | `col = value`         |
| `addIn(col, collection)`       | `col IN (...)`        |
| `addGt(col, value)`            | `col > value`         |
| `addGe(col, value)`            | `col >= value`        |
| `addLt(col, value)`            | `col < value`         |
| `addLe(col, value)`            | `col <= value`        |
| `addIsNull(col)`               | `col IS NULL`         |
| `addIsNotNull(col)`            | `col IS NOT NULL`     |
| `addLike(col, pattern, mode)`  | `col LIKE pattern`    |
| `addILike(col, pattern, mode)` | Case-insensitive LIKE |

`addILike` lowers the column in SQL but the pattern in Java, and the two can disagree on some
characters, so on CockroachDB use `CockroachDBRestrictions.caseInsensitiveLike` instead.

`addLike` and `addILike` take an optional `MatchMode` parameter: `MatchMode.ANYWHERE`,
`MatchMode.START`, `MatchMode.END`, or `MatchMode.EXACT` (default).

`like` only works on string columns. Value types wrapping a string can implement
`YawnStringifiable` to get `like` and the other string restrictions, as `EmailAddress` and `Token`
do. If a type you need doesn't yet, mark it rather than writing a custom restriction.

### Complex boolean logic with addOr

`addOr` accepts multiple restriction arguments. Each restriction is built using helper functions
from `YawnRestrictions`:

```kotlin
session.createYawnCriteria(DbAdCampaignTable) { campaigns ->
    addOr(
        YawnRestrictions.eq(campaigns.status, RUNNING),
        YawnRestrictions.and(
            YawnRestrictions.eq(campaigns.status, SCHEDULED),
            YawnRestrictions.le(campaigns.scheduledStartDate, cutoffDate),
        ),
    )
}.list()
```

This produces: `status = 'RUNNING' OR (status = 'SCHEDULED' AND scheduledStartDate <= cutoffDate)`.

For dynamic OR conditions built from a list, pass the list directly:

```kotlin
addOr(
    retrySchedule.mapIndexed { index, delay ->
        YawnRestrictions.and(
            YawnRestrictions.le(attempts, (index + 1).toLong()),
            YawnRestrictions.le(lastAttemptAt, now.minusMillis(delay)),
        )
    },
)
```

### Case-insensitive equality on dual-DB tables

MySQL `utf8mb4_*_ci` columns make `addEq` case-insensitive, but the same column on CockroachDB is
uncollated and case-sensitive. For a table that lives on both databases, use
`addMigratingEqIgnoreCase` or `addMigratingInIgnoreCase` (from `com.faire.persistence`) where the match
has to ignore case, such as emails:

```kotlin
session.createYawnCriteria(DbCrmMarketingCampaignRecipientTable) { recipients ->
    addEq(recipients.marketingCampaignToken, marketingCampaignToken)
    addMigratingEqIgnoreCase(session, recipients.emailAddress, emailAddress)
}.uniqueResult()
```

They run `addEq`/`addIn` on MySQL and `CockroachDBRestrictions.caseInsensitiveExactEqual`/
`caseInsensitiveIn` on CockroachDB, gated on `session.isCockroachDB()`. On MySQL this is plain
`eq`/`in`, so it is case-insensitive only if the column has a `_ci` collation. Token columns are often
`utf8mb4_bin`, so check before using it on one. For `like` and `<>` on CockroachDB, add
`CockroachDBRestrictions.caseInsensitiveLike(column, value, matchMode)` or
`caseInsensitiveExactNotEqual(column, value)`. Every `CockroachDBRestrictions` helper lowers both
sides in SQL, `lower(column) <op> lower(?)`.

`lower(column)` can't use a plain btree index on the column, but it can use an expression index on
`lower(column)`, which is the default for case-insensitive columns (see the `database-migrations`
skill). Without one, keep a more selective predicate in the same query. Use plain `addEq` for enums,
tokens and other values whose casing is deterministic. Once the table is CockroachDB-only, replace
the migrating helpers with `add(CockroachDBRestrictions.caseInsensitiveExactEqual(column, value))`
or `add(CockroachDBRestrictions.caseInsensitiveIn(column, values))`.

### Conditional filters

Since the criteria builder is a lambda, use plain Kotlin control flow for optional filters:

```kotlin
session.createYawnCriteria(DbBrandOrderTable) { orders ->
    addEq(orders.retailerToken, retailerToken)
    if (shippedAtStart != null) {
        addGe(orders.shippedAt, shippedAtStart)
    }
}.list()
```

## Ordering

```kotlin
session.createYawnCriteria(DbExampleTable) { examples ->
    orderDesc(examples.createdAt)
    orderAsc(examples.name)
}.list()
```

When paginating by a non-unique field, always add a unique tiebreaker (typically `token`) to
guarantee stable ordering:

```kotlin
orderDesc(examples.createdAt)
orderDesc(examples.token) // tiebreaker
```

## Terminal Operations

After building criteria, call a terminal to execute:

| Terminal          | Returns                         | Notes                                                                                                                                     |
| ----------------- | ------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- |
| `.list()`         | `List<T>`                       | All matching rows                                                                                                                         |
| `.uniqueResult()` | `T?`                            | One row or null if none; throws only if more than one row                                                                                 |
| `.first()`        | `T?`                            | First row or null if none. Does **not** throw on empty results (unlike Kotlin `List.first()`). Shorthand for maxResults(1).uniqueResult() |
| `.exists()`       | `Boolean`                       | True if any row matches                                                                                                                   |
| `.set()`          | `Set<T>`                        | All matching rows as a Set                                                                                                                |
| `.maxResults(n)`  | builder (chain before terminal) | Limits result count                                                                                                                       |
| `.offset(n)`      | builder (chain before terminal) | Offsets results (for limit+offset paging)                                                                                                 |
| `.maxBy { col }`  | `T?`                            | Row with the maximum value of `col`                                                                                                       |

Prefer `.maxResults(n)` (or pagination) on list queries whose result set isn't naturally bounded. For a single row,
use `.first()` rather than `.maxResults(1).list().firstOrNull()`.

### Built-in pagination

Yawn provides a `Page` model and pagination methods so you don't need to manage offsets manually:

```kotlin
// Create a Page from a page number and size
val page = PageNumber.starting() / 20

// For an index coming from a variable, such as a request param
// When migrating, make sure to track down and understand if it should be one- or zero-indexed
val requestedPage = PageNumber.oneIndexed(pageNumber) / 20

// Paginated query with total count
val result: PaginationResult<DbExample> = session.createYawnCriteria(DbExampleTable) { examples ->
    addEq(examples.ownerToken, ownerToken)
}.listPaginatedWithTotalResults(
    page = page,
    orders = listOf { YawnQueryOrder.desc(createdAt) },
    uniqueColumn = { token },
)
// result.results, result.totalResults, result.hasNext()
```

Available pagination methods:

- `listPaginated(page, orders)` — returns `List<T>` for the page
- `listPaginatedWithTotalResults(page, orders, uniqueColumn)` — returns `PaginationResult<T>`
  with `results`, `totalResults`, and `hasNext()`
- `doPaginated(pageSize, orders) { batch -> ... }` — iterates over all rows in batches

Cursor-based pagination for deep paging over large, growing datasets is covered in
`references/advanced-patterns.md`.

## Joins

Use `join()` inside the criteria lambda to join related tables. The return value is a reference
to the joined table's columns:

```kotlin
session.createYawnCriteria(DbStudentTable) { students ->
    val majors = join(students.major)
    addEq(majors.name, "Biology")
}.list()
```

Join types can be specified: `INNER_JOIN` (default), `LEFT_OUTER_JOIN`, `RIGHT_OUTER_JOIN`,
`FULL_JOIN` via the `joinType` parameter.

Joining collections (OneToMany, ManyToMany) eagerly fetches the related entities, avoiding
N+1 queries:

```kotlin
session.createYawnCriteria(DbBrandOrderTable) { orders ->
    join(orders.orderItems) // eager as OrderConsolidator always reads items
    join(orders.summaries) // eager for the proto conversion
    addEq(orders.retailerToken, retailerToken)
}.list()
```

A `join(...)` whose result isn't assigned is only there for eager loading, so give it a terse
inline comment naming what reads the association, such as `// eager for <consumer>`.

### Foreign key optimization

When you only need to filter by the foreign key ID (not access joined columns), use
`.foreignKey` instead of a full join. This avoids the join overhead entirely:

```kotlin
// Full join (unnecessary if you only need the FK)
session.createYawnCriteria(DbPersonTable) { people ->
    val authors = join(people.author)
    addEq(authors.id, authorId)
}.uniqueResult()

// Foreign key access (no join, same result)
session.createYawnCriteria(DbPersonTable) { people ->
    addEq(people.author.foreignKey, authorId)
}.uniqueResult()
```

This is an important optimization. Use `.foreignKey` whenever you're filtering by a related
entity's ID or checking existence — the generated SQL skips the JOIN clause.

### Storing join references for later use

When you need to access a joined table outside the lambda (e.g., in a separate projection step),
use `joinRef`:

```kotlin
val criteria = session.createYawnCriteria(DbProductTable)
val metricsRef = criteria.joinRef { metrics }

criteria.applyFilter { products ->
    val metrics = metricsRef.get(products)
    addEq(products.brandToken, brandToken)
    addGe(metrics.clicks, minClicks)
}
```

## Projections

Projections let you fetch specific columns or computed values instead of full entities. Use
`createYawnProjectedCriteria` instead of `createYawnCriteria`.

Yawn fully supports projections — use them. When you only need a subset of an entity's fields
(e.g., just the token and a status, or a count grouped by some column), project those columns
directly in the query rather than fetching full entities and mapping in Kotlin. Projections push
the work to the database, which reduces memory usage and network transfer. This matters
especially for large result sets or aggregations.

```kotlin
// Prefer this — project only what you need
val tokenToStatus: Map<Token<ORDER>, OrderStatus> =
    session.createYawnProjectedCriteria(DbOrderTable) { orders ->
        addIn(orders.token, orderTokens)
        project(YawnProjections.pair(orders.token, orders.status))
    }.list().toMap()

// Avoid this — fetches every column just to extract two fields
val tokenToStatus: Map<Token<ORDER>, OrderStatus> =
    session.createYawnCriteria(DbOrderTable) { orders ->
        addIn(orders.token, orderTokens)
    }.list().associate { it.token to it.status }
```

### Single column

```kotlin
val names: List<String> = session.createYawnProjectedCriteria(DbBookTable) { books ->
    addEq(books.author, "Tolkien")
    project(books.name)
}.list()
```

### Pair projection

For key-value results, use `YawnProjections.pair()`:

```kotlin
val statusByToken: Map<Token<BRAND>, FulfilledByFaireStatusType> =
    session.createYawnProjectedCriteria(DbBrandTable) { brands ->
        addIn(brands.token, brandTokens)
        project(YawnProjections.pair(brands.token, brands.fulfilledByFaireStatus))
    }.list().toMap()
```

### Data class projection with @YawnProjection

For multi-column projections, define a data class annotated with `@YawnProjection`. The Yawn
processor generates a companion `*Projection` class with a `create()` factory:

```kotlin
@YawnProjection
data class CartItemInfo(
    val productToken: Token<PRODUCT>,
    val addedAt: DateTime,
)

// Usage — note the generated class name: {OuterClass}_{DataClass}Projection
// If the data class is top-level, just {DataClass}Projection
val items = session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
    addEq(cartItems.cartToken, cartToken)
    project(
        CartItemQueries_CartItemInfoProjection.create(
            productToken = YawnProjections.groupBy(cartItems.productToken),
            addedAt = YawnProjections.max(cartItems.createdAt),
        ),
    )
}.list()
```

The generated `Projection.create()` factory accepts column references or aggregation expressions
for each field. Always use named parameters for clarity. When the result ends up in a data class,
project into it directly rather than projecting a `Pair` or `Triple` and mapping it afterwards.
To post-process a single field in memory so it fits the data class, wrap its projection in
`YawnProjections.mapping(...)`:

```kotlin
@YawnProjection
data class OrderItemSummary(
    val quantity: Long,
    val productId: Id<DbBackendProduct>,
)

OrderItemQueries_OrderItemSummaryProjection.create(
    quantity = orderItems.quantity,
    productId = YawnProjections.mapping(orderItems.product.foreignKey) { it.castAs() },
)
```

**Naming of the generated projection class**: if the `@YawnProjection` data class is nested
inside an object (like a Queries object), the generated name is
`{EnclosingObject}_{DataClass}Projection`. If it's a top-level class, it's
`{DataClass}Projection`.

### Distinct projected results

Projected query builders support query-level `SELECT DISTINCT` via `.distinct()`:

```kotlin
val authorNames = session.createYawnProjectedCriteria(DbBookTable) { books ->
    val authors = join(books.author)
    project(authors.name)
}.distinct().list()
```

This applies distinctness to the full projected row. For multi-column projections, all projected
fields participate in the `SELECT DISTINCT`.

### Aggregations

Aggregation functions are available via `YawnProjections`:

| Function                             | SQL equivalent        |
| ------------------------------------ | --------------------- |
| `YawnProjections.count(col)`         | `COUNT(col)`          |
| `YawnProjections.countDistinct(col)` | `COUNT(DISTINCT col)` |
| `YawnProjections.sum(col)`           | `SUM(col)`            |
| `YawnProjections.avg(col)`           | `AVG(col)`            |
| `YawnProjections.min(col)`           | `MIN(col)`            |
| `YawnProjections.max(col)`           | `MAX(col)`            |
| `YawnProjections.groupBy(col)`       | `GROUP BY col`        |

Aggregations work in any projection context — single column, pair, or `Projection.create()`:

```kotlin
// Single aggregation
val totalOrders: Long = session.createYawnProjectedCriteria(DbOrderTable) { orders ->
    addEq(orders.brandToken, brandToken)
    project(YawnProjections.count(orders.id))
}.uniqueResult()

// Multi-column with @YawnProjection
session.createYawnProjectedCriteria(DbOrderItemTable) { items ->
    addEq(items.brandToken, brandToken)
    project(
        OrderSummaryProjection.create(
            brandToken = YawnProjections.groupBy(items.brandToken),
            totalQuantity = YawnProjections.sum(items.quantity),
            orderCount = YawnProjections.countDistinct(items.orderToken),
        ),
    )
}.list()
```

`countDistinct` is single-column; there is no multi-column form or `concat` projection. To count
distinct `(colA, colB)` pairs (MySQL `COUNT(DISTINCT a, b)`), group by `colA`, `countDistinct(colB)`
per group, and sum the per-group counts in Kotlin — only do this when the group count is
small/bounded:

```kotlin
session.createYawnProjectedCriteria(DbVisitTable) { v ->
    addEq(v.brandToken, brandToken)
    project(CollectionVisitorCountProjection.create(
        collectionToken = YawnProjections.groupBy(v.cid.collectionToken),
        distinctRetailers = YawnProjections.countDistinct(v.cid.retailerToken),
    ))
}.list().sumOf { it.distinctRetailers }
```

## Correlated EXISTS subqueries

Use `createProjectedSubQuery` inside the outer criteria lambda. Call `.forSubQuery()` on the
inner table, correlate with `.foreignKey`, project `YawnProjections.selectConstant("1")`, and
wire it with `addExists` (or `addNotExists`):

```kotlin
session.createYawnCriteria(DbOrderTable) { orders ->
    val shippedItems = createProjectedSubQuery(
        DbOrderItemTable.forSubQuery(),
    ) { items ->
        addEq(items.order.foreignKey, orders.id)
        addEq(items.state, SHIPPED)
        project(YawnProjections.selectConstant("1"))
    }
    addExists(shippedItems)
}.list()
```

Do not replace this with a join when you only need existence. More subquery, filter, and
nullability patterns: `references/advanced-patterns.md`.

## Common Gotchas

1. **Pass the table reference, not the entity class.** `createYawnCriteria(DbPaymentTable)`,
   not `createYawnCriteria(DbPayment::class)`.

2. **No string column names.** Every column access goes through the table definition parameter.
   If you find yourself writing a string, you're doing it wrong.

3. **Use `.foreignKey` when filtering by a related entity's ID.** A full `join()` just to
   access the ID column adds unnecessary SQL overhead.

4. **Bound list queries that aren't naturally bounded.** See [Terminal Operations](#terminal-operations).

5. **Generated projection class naming.** If your `@YawnProjection` data class is nested in
   `FooQueries`, the generated class is `FooQueries_MyProjectionProjection`. If it's top-level,
   it's `MyProjectionProjection`. The suffix is always `Projection`.

6. **Use `.forSubQuery()` for correlated subqueries.** Regular table references won't work
   inside `createProjectedSubQuery` — you need the subquery variant.

7. **Projections require `createYawnProjectedCriteria`.** You can't call `project()` inside
   a regular `createYawnCriteria` lambda.

8. **Don't wrap a single predicate in `addOr`.** If you only have one condition, call the
   restriction directly (e.g., `addEq`, `addIsNull`, `addGt`) rather than wrapping it.

9. **Yawn `.first()` is not Kotlin `List.first()`.** Criteria `.first()` returns `T?` and
   yields `null` when no rows match. Do not flag empty-result call sites as throwing
   `NoSuchElementException`, and do not rewrite them to `.list().firstOrNull()`,
   `.firstOrNull()`, try/catch, or `assertThatThrownBy`. Handle absence as a nullable
   `T?` (or `assertThat(criteria.first()).isNull()` in tests). `.uniqueResult()` is also
   `T?` and returns null when empty; it throws only when more than one row matches.
