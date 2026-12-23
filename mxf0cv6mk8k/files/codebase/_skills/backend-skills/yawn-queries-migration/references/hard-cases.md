# Yawn Migration Hard Cases

Sites that cannot be translated line by line. Classify them before editing (see the workflow in
`SKILL.md`).

- [Helpers returning TypedCriteria across modules](#helpers-returning-typedcriteria-across-modules)
- [Nullable columns in projections and group-bys](#nullable-columns-in-projections-and-group-bys)
- [Hibernate features without a direct Yawn call](#hibernate-features-without-a-direct-yawn-call)

## Helpers Returning TypedCriteria Across Modules

Some helpers return a `TypedCriteria` that callers, often in other modules, extend with more
filters, aliases, or projections. Yawn builders are mutable and can be handed out and extended the
same way (see
[Building Queries Piecemeal](https://github.com/Faire/yawn/blob/main/docs/piecemeal_queries.md)),
so a shared helper should stay a helper:

- Add a Yawn version next to the legacy one that returns an `EntityYawnQueryBuilder`. Callers add
  their filters with `applyFilter` and run the query. Migrate callers onto it one at a time, and
  delete the `TypedCriteria` version once its last caller has moved.
- When several additions need the same join, use `getOrCreateJoinRef` so they constrain the same
  joined row instead of adding duplicate joins. If one base query runs several variations,
  `clone()` it before they diverge.
- Yawn orders by column reference, so a string column-name parameter (for example
  `orderAsc: String?`) must become a typed option, such as an enum mapped to columns.

```kotlin
// Legacy helper: kept until its last caller migrates
fun activeFoosCriteria(session: ReadSession): TypedCriteria<DbFoo> {
    return session.createCriteria<DbFoo>()
        .addEq("state", ACTIVE)
}

// Yawn version for migrated callers
fun activeFoos(session: ReadSession): EntityYawnQueryBuilder<DbFoo, DbFooTableDefType> {
    return session.createYawnCriteria(DbFooTable) { foos ->
        addEq(foos.state, ACTIVE)
    }
}

// Migrated caller
FooQueries.activeFoos(session)
    .applyFilter { foos -> addEq(foos.brandToken, brandToken) }
    .list()
```

Fold the helper into concrete methods on the queries object only when it did not make sense as a
helper to begin with, for example when it has a single caller. The legacy query then only existed
as helper plus caller additions: write the combined query out and compare it filter by filter with
the new method, including null handling.

Call out any helper signature change in the PR description.

## Nullable Columns in Projections and Group-Bys

A nullable column stays nullable through a projection, and `YawnProjections.groupBy` on a nullable
column emits a row whose key is null. Legacy `setMappedProjection` targets often hid this behind
`lateinit` or primitive fields, which break or silently coerce when that row arrives. A
`@YawnProjection` makes nullability explicit, so the migration is where it must be decided.

- If the consumer can handle nulls, declare the `@YawnProjection` fields nullable and handle them.
- If the consumer needs non-null values, filter in the query. `addIsNotNull(column)` returns a
  non-null column def for that column: project and group by the returned def, so the projection
  fields are non-null and no `!!` is needed.
- Filtering out null rows changes the result set. Check what the legacy path did with those rows,
  and what any reference implementation does, and call the change out in the PR.

```kotlin
// Before: a product without a ship window produces a null-key group, which breaks on the
// non-null lateinit fields of PreorderDateCount
session.createCriteria<DbBackendProduct>()
    .addEq("brandToken", brandToken)
    .setMappedProjection<PreorderDateCount>(
        Projections.projectionList()
            .add(Projections.groupProperty("orderability.expectedShipDate"), "expectedShipDate")
            .add(Projections.groupProperty("orderability.expectedShipWindowDays"), "expectedShipWindowDays")
            .add(Projections.rowCount(), "productCount"),
    )
    .list()

// WRONG: nullable projection fields, then `!!` throws on the null-key group
session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
    addEq(products.brandToken, brandToken)
    project(
        PreorderDateCountProjection.create(
            expectedShipDate = YawnProjections.groupBy(products.orderability.expectedShipDate),
            expectedShipWindowDays = YawnProjections.groupBy(products.orderability.expectedShipWindowDays),
            productCount = YawnProjections.count(products.id),
        ),
    )
}.list().map { row -> ShipWindow(row.expectedShipDate!!, row.expectedShipWindowDays!!) }

// CORRECT: group by the non-null defs returned by addIsNotNull. Dropping products without a
// ship window is a behavior change; call it out in the PR.
session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
    addEq(products.brandToken, brandToken)
    val expectedShipDate = addIsNotNull(products.orderability.expectedShipDate)
    val expectedShipWindowDays = addIsNotNull(products.orderability.expectedShipWindowDays)
    project(
        PreorderDateCountProjection.create(
            expectedShipDate = YawnProjections.groupBy(expectedShipDate),
            expectedShipWindowDays = YawnProjections.groupBy(expectedShipWindowDays),
            productCount = YawnProjections.count(products.id),
        ),
    )
}.list().map { row -> ShipWindow(row.expectedShipDate, row.expectedShipWindowDays) }
```

## Hibernate Features Without a Direct Yawn Call

Most of these have a Yawn path; only `HAVING` is a real gap today.

| Legacy                                                                   | Yawn path                                                                                                                                                                                                            | Status                   |
| ------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------ |
| `addQueryHint("...")`                                                    | `.addQueryHint("...")` on the Yawn builder (for example `PaymentPlanQueries`). Preserve hints exactly; they are usually there for performance.                                                                       | Supported                |
| `Subqueries.exists`/`notExists` with `addEqProperty`                     | `createProjectedSubQuery(DbFooTable.forSubQuery())` + `addExists`/`addNotExists`, correlated with a column-to-column `addEq` (see the `yawn` skill). Only works when the outer query is Yawn: migrate both together. | Supported                |
| `Restrictions.sqlRestriction(...)` or another raw `Criterion`            | A class implementing `YawnQueryRestriction<T>` whose `compile(context)` returns the `Criterion`, added with `add(YawnQueryCriterion(...))` (for example `SeasonalShipDateWithinRange` in `ProductOptionQueries`).    | Supported (escape hatch) |
| `Projections.sqlProjection(...)`, `setResultTransformer(RowTransformer)` | A class implementing `YawnQueryProjection<T, R>`: `compile(context)` returns the Hibernate `Projection`, `project(value)` maps the row (for example `DailyOrderMetricsProjection` in `RetailerAnalyticsQueries`).    | Supported (escape hatch) |
| `Projections.sqlGroupProjection` with inline `HAVING`                    | None native. Existing code falls back to `asTypedCriteria()`, which is banned. A custom `YawnQueryProjection` wrapping the `sqlGroupProjection` is the likely route but has no precedent yet.                        | Gap                      |

When a site needs a gap feature, or an escape hatch you cannot prove with a test:

- Do not improvise: no `asTypedCriteria()`, no `@Suppress`, no moving the filter into Kotlin
  unless the result set is small and bounded and the PR calls out the behavior change.
- Leave the site on legacy criteria, record it on the ticket with the feature it needs, and
  migrate the rest of the file.
