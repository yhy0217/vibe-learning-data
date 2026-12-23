# TableDef naming convention

Applies only when you are also creating or fixing the provider's `TableDef` — i.e. you are
creating a new provider, or the existing provider's `TableDef` has entity-prefixed `val` names.
Skip this if the provider already exists and its `TableDef` val names are already clean.

The `TableDef` `val` names should match the data class and proto field names. Only the DynamoDB
column name string retains the entity-specific prefix:

```kotlin
class CompassPdpProductAspectsTableDef : SimpleDynamoTableDef<Token<PRODUCT>>() {
    override val tableName = "flare-host.compass_pdp_product_aspects"
    override val primaryKey = TokenPartitionDynamoKeyDef<PRODUCT>("product_token")
    override val tableNamingSchema = TableNamingSchema.STANDARD

    val c1Category = StringColumnDef("c1_category", required = false)
    val oneLineSummary = StringColumnDef("one_line_summary", required = false)
    val aspects = JsonColumnDef(                          // NOT "productAspects"
        type = object : TypeLiteral<Map<String, String>>() {},
        name = "product_aspects_json",                    // DynamoDB column keeps prefix
        required = false,
    )
    val version = StringColumnDef("version", required = false)
}
```

This means `convertFromDynamo` and `columnMapping` use the same field names everywhere:

```kotlin
override fun convertFromDynamo(parser: Parser): ProductAspectsRecord {
    return ProductAspectsRecord(
        token = parser.key { primaryKey },
        c1Category = parser.get { c1Category },       // tableDef val == data class field
        oneLineSummary = parser.get { oneLineSummary },
        aspects = parser.get { aspects },
        version = parser.get { version },
    )
}

override fun columnMapping(value: ProductAspectsRecord): Set<DynamoColumnMapping<*>> {
    return setOf(
        DynamoColumnMapping(tableDef.c1Category, value.c1Category),
        DynamoColumnMapping(tableDef.oneLineSummary, value.oneLineSummary),
        DynamoColumnMapping(tableDef.aspects, value.aspects),
        DynamoColumnMapping(tableDef.version, value.version),
    )
}
```
