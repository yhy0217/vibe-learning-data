# Migrating Backfills

Switch the backfill to the Yawn flavour of its base class (all in
`com.faire.persistence.entity_backfill`) and override `criteria` instead of `backfillCriteria`:

| Legacy base class                             | Yawn base class                                  | Yawn override                                  |
| --------------------------------------------- | ------------------------------------------------ | ---------------------------------------------- |
| `EntityBackfill<T>`                           | `YawnBackfill<T>`                                | `criteria(session)`                            |
| `ParameterizedEntityBackfill<T, P>`           | `YawnParameterizedBackfill<T, P>`                | `criteria(session, config: BackfillConfig<P>)` |
| `ExposedEntityBackfill<E, T>`                 | `YawnExposedEntityBackfill<E, T>`                | `criteria(session)`                            |
| `ParameterizedExposedEntityBackfill<E, T, P>` | `YawnExposedEntityParametrizedBackfill<E, T, P>` | `criteria(session, parameters: P)`             |

```kotlin
// Before
class MyBackfill @Inject constructor() : EntityBackfill<DbFoo>() {
    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<NoParameters>,
    ): TypedCriteria<DbFoo> {
        return session.createCriteria()
    }
}

// After
class MyBackfill @Inject constructor() : YawnBackfill<DbFoo>() {
    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbFoo, *> {
        return session.createYawnCriteria(DbFooTable)
    }
}
```

Key differences:

- Base class: legacy backfill → its Yawn flavour from the table above
- Override method: `backfillCriteria(session, config)` → `criteria(...)`
- Return type: `TypedCriteria<T>` → `EntityYawnQueryBuilder<T, *>`

Swapping the base class is what lets a backfill drop `TypedCriteria`: the Yawn base classes do the
conversion, so there is no need to keep the legacy base class and bridge with `asTypedCriteria()`.
