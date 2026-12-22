package com.faire.backfila.client.internal

import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.PrimaryKeyCursorAdapter
import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import okio.ByteString.Companion.encodeUtf8
import org.hibernate.type.StringType
import javax.persistence.Table

/**
 * Computes backfill ranges assuming there is one partition by getting the max of the iteration key.
 */
class UnshardedHibernateBoundingRangeStrategy<E : DbEntity, Pkey : Any, Param : Any>(
    private val partitionProvider: PartitionProvider,
) : BoundingRangeStrategy<E, Pkey, Param> {
    override fun computeBoundingRangeMax(
        backfill: Backfill<E, Pkey, Param>,
        partitionName: String,
        previousEndKey: Pkey?,
        backfillRangeStart: Pkey,
        backfillRangeEnd: Pkey,
        scanSize: Long?,
        primaryKeyCursorAdapter: PrimaryKeyCursorAdapter<Pkey>,
        config: BackfillConfig<Param>,
    ): Pkey? {
        return partitionProvider.transaction(partitionName) { session ->
            selectMaxBound(
                backfill,
                session,
                schemaAndTable(backfill, config),
                previousEndKey,
                backfillRangeStart,
                backfillRangeEnd,
                scanSize,
                primaryKeyCursorAdapter,
                config,
            )
        }
    }
}

private fun <E : DbEntity, Pkey : Any, Param : Any> selectMaxBound(
    backfill: Backfill<E, Pkey, Param>,
    session: ReadSession,
    schemaAndTable: String,
    previousEndKey: Pkey?,
    backfillRangeStart: Pkey,
    backfillRangeEnd: Pkey,
    scanSize: Long?,
    primaryKeyCursorAdapter: PrimaryKeyCursorAdapter<Pkey>,
    config: BackfillConfig<Param>,
): Pkey? {
    // Hibernate doesn't support subqueries in FROM, and we don't want to read in 100k+ records,
    // so we use raw SQL here.
    val pkeyName = backfill.primaryKeyName(config)
    val where = when {
        previousEndKey != null -> "WHERE $pkeyName > :range_start"
        else -> "WHERE $pkeyName >= :range_start"
    } + " AND $pkeyName <= :range_end"

    val sql = """
        |SELECT MAX(s.$pkeyName) AS result FROM
        | (SELECT DISTINCT $pkeyName FROM $schemaAndTable
        | $where
        | ORDER BY $pkeyName
        | LIMIT $scanSize) s
    """.trimMargin()

    val rangeStart = primaryKeyCursorAdapter.toDatabaseColumn(previousEndKey ?: backfillRangeStart)
    val rangeEnd = primaryKeyCursorAdapter.toDatabaseColumn(backfillRangeEnd)

    return session.hibernateSession()
        .createNativeQuery(sql)
        .setParameter("range_start", rangeStart)
        .setParameter("range_end", rangeEnd)
        .addScalar("result", StringType())
        .uniqueResult()
        ?.let { result ->
            // This will work for primitive types (int, long, string) but may require a new function e.g. fromDatabaseColumn
            // for other types. Generally, [fromByteString] is meant to convert from the internal cursor representation to
            // java types, but here we are using it to convert from the DB representation to our java type.
            primaryKeyCursorAdapter.fromByteString((result as String).encodeUtf8()).getOrNull()
        }
}

private fun <E : DbEntity, Pkey : Any, Param : Any> schemaAndTable(
    backfill: Backfill<E, Pkey, Param>,
    config: BackfillConfig<Param>,
): String {
    val tableAnnotation = backfill.entityClass(config).getAnnotation(Table::class.java)
    val schema = tableAnnotation.schema
    val table = tableAnnotation.name
    return when {
        schema.isEmpty() -> table
        else -> "$schema.$table"
    }
}
