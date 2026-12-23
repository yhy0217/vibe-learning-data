# Yawn: Advanced Query Patterns

Specialized Yawn patterns that build on the core query-writing guidance in `SKILL.md`. Read the
section you need — each is self-contained.

- [Cursor-based pagination](#cursor-based-pagination)
- [Subqueries](#subqueries)
- [Reusable filters with applyFilter and extensions](#reusable-filters-with-applyfilter-and-extensions)
- [Nullability](#nullability)

## Cursor-based pagination

When paginating over large, growing datasets where users may page deep into results, cursor-based
pagination avoids the performance cost of high offsets. Use `addOr` with a tiebreaker to pick up
where the previous page left off:

```kotlin
fun findByOwnerTokenPaginated(
    session: ReadSession,
    ownerToken: Token<OWNER>,
    cursorToken: Token<EXAMPLE>?,
    fetchSize: Int,
): List<DbExample> {
    val cursor = cursorToken?.let { session.load(DbExample::class, it) }
    return session.createYawnCriteria(DbExampleTable) { examples ->
        addEq(examples.ownerToken, ownerToken)
        if (cursor != null) {
            addOr(
                YawnRestrictions.lt(examples.createdAt, cursor.createdAt),
                YawnRestrictions.and(
                    YawnRestrictions.eq(examples.createdAt, cursor.createdAt),
                    YawnRestrictions.lt(examples.token, cursor.token),
                ),
            )
        }
        orderDesc(examples.createdAt)
        orderDesc(examples.token) // tiebreaker for stable ordering
    }.maxResults(fetchSize).list()
}
```

## Subqueries

### Non-correlated subqueries (detached criteria)

Use `createProjectedDetachedCriteria` to build a subquery that runs independently of the outer
query. Common for `IN` clauses:

```kotlin
val authorNames = createProjectedDetachedCriteria(DbPersonTable) { person ->
    addLike(person.name, "J.%")
    project(person.name)
}.distinct()

session.createYawnCriteria(DbBookTable) { books ->
    addIn(books.authorName, authorNames)
    addLt(books.numberOfPages, 500)
}.list()
```

### Correlated subqueries

Use `createProjectedSubQuery` inside a criteria lambda to build a subquery that references
columns from the outer query. This is how you express EXISTS/NOT EXISTS patterns:

```kotlin
session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrders ->
    addIsNotNull(brandOrders.shippedAt)
    addIsNull(brandOrders.deliveredAt)

    val deliveredShipments = createProjectedSubQuery(
        DbShipmentItemTable.forSubQuery(),
    ) { shipmentItems ->
        // Reference outer query via foreignKey
        addEq(shipmentItems.brandOrder.foreignKey, brandOrders.id)
        val shipments = join(shipmentItems.shipment)
        addIsNotNull(shipments.deliveredAt)
        project(YawnProjections.selectConstant("1"))
    }

    addExists(deliveredShipments)
    project(brandOrders.id)
}.set()
```

Key points for correlated subqueries:

- Call `.forSubQuery()` on the table reference to get a subquery-compatible version
- **Correlate via `.foreignKey`** — use the foreign key relationship to reference the outer
  query (e.g., `addEq(innerTable.outerEntity.foreignKey, outerTable.id)`). This is the
  standard pattern seen throughout the codebase (see `BrandOrderQueries` for examples).
  Using `.foreignKey` generates a direct column comparison without an unnecessary join.
- Use `YawnProjections.selectConstant("1")` as the projection for EXISTS checks — the
  value doesn't matter, only whether rows exist
- Use `addExists(subQuery)` or `addNotExists(subQuery)` to wire it into the outer query
- You can join tables inside subqueries just like in regular queries

## Reusable filters with applyFilter and extensions

### applyFilter

`applyFilter` lets you modify criteria after initial construction. It returns the builder
for chaining:

```kotlin
fun baseQuery(session: ReadSession): EntityYawnQueryBuilder<DbCampaign, DbCampaignTableDef<DbCampaign>> {
    return session.createYawnCriteria(DbCampaignTable) { campaigns ->
        addEq(campaigns.alphaCampaign, false)
    }
}

// Later, add more filters:
baseQuery(session)
    .applyFilter { campaigns ->
        val advertisers = join(campaigns.advertiser)
        addEq(advertisers.brandToken, brandToken)
    }.exists()
```

### Extension functions for reusable patterns

When you find the same filter logic repeated across multiple queries, extract it as an
extension on `TypeSafeCriteriaBuilder`:

```kotlin
fun <T : Any, DEF : YawnTableDef<T, T>>
    TypeSafeCriteriaBuilder<T, DEF>.addRetryScheduleFilter(
        attemptsColumn: DEF.() -> YawnTableDef<T, *>.ColumnDef<Long>,
        lastAttemptAtColumn: DEF.() -> YawnTableDef<T, *>.ColumnDef<DateTime?>,
        retrySchedule: List<Long>,
        now: DateTime,
    ): TypeSafeCriteriaBuilder<T, DEF> {
    return this.applyFilter { tableDef ->
        val attempts = attemptsColumn(tableDef)
        val lastAttemptAt = lastAttemptAtColumn(tableDef)
        addIsNotNull(lastAttemptAt)
        addOr(
            retrySchedule.mapIndexed { index, delay ->
                YawnRestrictions.and(
                    YawnRestrictions.le(attempts, (index + 1).toLong()),
                    YawnRestrictions.le(lastAttemptAt, now.minusMillis(delay)),
                )
            },
        )
    }
}
```

Column references are passed as lambdas (`DEF.() -> ColumnDef<T>`) so the extension works
across different entities that share the same pattern.

## Nullability

Yawn enforces null safety at the type level. Some things to know:

- `addIsNull(col)` and `addIsNotNull(col)` work on nullable columns
- `addIsNotNull(col)` returns a non-nullable column reference (`YawnColumnDef<F & Any>`), so
  you can use the result in subsequent restrictions without null handling
- `nullable(col)` is a function available inside the criteria lambda (defined on
  `BaseTypeSafeCriteriaQuery`) that converts a non-nullable `YawnColumnDef<F>` to
  `YawnColumnDef<F?>`. Use it when you need to pass a non-nullable column where a nullable
  type is expected — for example, in a projection field typed as nullable:

  ```kotlin
  // projection field expects nullable token, but products.token is non-null
  productToken = nullable(products.token),
  ```

- `YawnProjections.coalesce(projection, defaultValue)` wraps another projection and provides
  a default value when the result is null
- `YawnProjections.null()` projects an explicit null value
