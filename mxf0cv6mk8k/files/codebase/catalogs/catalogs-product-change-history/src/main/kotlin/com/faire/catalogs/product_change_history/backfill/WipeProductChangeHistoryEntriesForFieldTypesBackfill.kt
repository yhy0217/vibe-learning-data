package com.faire.catalogs.product_change_history.backfill

import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.UnshardedPartitionProvider
import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntryTable
import com.faire.catalogs.product_change_history.service.persistence.ProductChangeHistoryTimestampConverter
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductFieldChange.FieldType
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.format.ISODateTimeFormat

private val logger = Logger.getLogger(ProductArea.PRODUCT_CHANGE_HISTORY)

/**
 * Backfill to delete product change history entries for specific field types.
 *
 * This backfill is used to delete change entries of a specific field type. Use cases include:
 * - Removing low-quality change logs as a new field type is being recorded
 * - Removing change logs for a field type after doing a gradual rollout of a field type,
 *   to avoid customer confusion if some change entries get recorded but not others
 *
 * Backfila pages through the distinct product tokens that have matching entries. Product token is the first column
 * of the primary key, (product_token, token), so every read and delete stays on the primary key and the backfill
 * doesn't depend on any secondary index. Product token isn't unique in this table, which is fine because Backfila
 * pages over distinct values: each batch is a set of products, and every product lands in exactly one batch.
 */
@MovedFrom("com.faire.catalogs.product_change_history.backfills.WipeProductChangeHistoryEntriesForFieldTypesBackfill")
@NeverNotify
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class WipeProductChangeHistoryEntriesForFieldTypesBackfill @Inject internal constructor(
    private val transactor: Transactor,
    private val catalogsDatabase: CatalogsDatabase,
) : Backfill<
    DbProductChangeHistoryEntry,
    Token<PRODUCT>,
    WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters,
    >() {

    override fun partitionProvider(): PartitionProvider = UnshardedPartitionProvider(transactor)

    override fun primaryKeyName(): String = "product_token"

    override fun primaryKeyHibernateName(): String = "productToken"

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): TypedCriteria<DbProductChangeHistoryEntry> {
        return matchingEntries(session, config.parameters).asTypedCriteria()
    }

    /**
     * Deletes the matching entries of every product in the batch. Each statement deletes at most 1000 rows, so
     * transactions stay small even for products with over a million entries. It repeats until a statement deletes
     * nothing, which keeps the chunk size in one place, the SQL. A dry run only counts the matching entries.
     */
    override fun runBatch(keys: List<Token<PRODUCT>>, config: BackfillConfig<Parameters>) {
        if (config.dryRun) {
            val entryCount = transactor.callPrimaryReadOnly { session ->
                matchingEntries(session, config.parameters, keys).rowCount()
            }
            logger.info("Would delete entries", mapOf("productCount" to keys.size, "entryCount" to entryCount))
            return
        }

        val productTokens = keys.map { it.id }
        val fieldTypes = config.parameters.fieldTypes.map { it.name }
        val changedAtBefore = config.parameters.changedAtBefore
            ?.let { ProductChangeHistoryTimestampConverter.toColumnValue(it) }
        val queries = catalogsDatabase.productChangeHistoryEntryQueries
        do {
            val deletedCount = transactor.callPrimary {
                if (changedAtBefore == null) {
                    queries.deleteEntriesForFieldTypes(
                        productTokens = productTokens,
                        fieldTypes = fieldTypes,
                    )
                } else {
                    queries.deleteEntriesForFieldTypesChangedBefore(
                        productTokens = productTokens,
                        fieldTypes = fieldTypes,
                        changedAtBefore = changedAtBefore,
                    )
                }.value
            }
        } while (deletedCount > 0)
    }

    /**
     * Entries matching the backfill parameters, optionally narrowed to [productTokens]. Backfila uses it without
     * product tokens to find batch ranges; dry runs use it to count the entries in a batch.
     */
    private fun matchingEntries(
        session: ReadSession,
        parameters: Parameters,
        productTokens: List<Token<PRODUCT>>? = null,
    ): EntityYawnQueryBuilder<DbProductChangeHistoryEntry, *> {
        return session.createYawnCriteria(DbProductChangeHistoryEntryTable) { entry ->
            productTokens?.let { addIn(entry.productToken, it) }
            addIn(entry.fieldType, parameters.fieldTypes)
            parameters.changedAtBefore?.let { addLt(entry.changedAt, it) }
        }
    }

    /**
     * Parameters for the backfill.
     *
     * @param fieldTypesString Comma-separated list of ProductFieldChange.FieldType values to filter on.
     *   Must not be empty - at least one field type must be specified.
     * @param changedAtBeforeString Optional ISO 8601 date string (e.g., "2024-01-01T00:00:00Z", "2024-01-01").
     *   If provided, only entries with changedAt before this date will be deleted.
     */
    data class Parameters(
        val fieldTypesString: String = "",
        val changedAtBeforeString: String = "",
    ) {
        /**
         * The set of field types to filter on.
         * Must not be empty - at least one field type must be specified.
         */
        val fieldTypes: Set<FieldType> = try {
            fieldTypesString.splitToSequence(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapToSet { FieldType.valueOf(it) }
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException(
                "fieldTypes parameter must not be empty, and must be a valid enum of ProductFieldChange.FieldType",
                e,
            )
        }

        /**
         * Optional date filter - only entries with changedAt before this date will be deleted.
         * Null if no date filtering is needed.
         */
        val changedAtBefore: DateTime? = if (changedAtBeforeString.isBlank()) {
            null
        } else {
            try {
                ISODateTimeFormat.dateTimeParser().parseDateTime(changedAtBeforeString)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException(
                    "changedAtBeforeString must be a valid ISO 8601 date (e.g., '2024-01-01T00:00:00Z', '2024-01-01')",
                    e,
                )
            }
        }

        init {
            require(fieldTypes.isNotEmpty()) {
                "fieldTypes parameter must not be empty, and must be a valid enum of ProductFieldChange.FieldType"
            }
        }

        constructor(vararg fieldTypes: FieldType) : this(fieldTypes.joinToString(",") { it.name })

        constructor(
            fieldTypes: Array<out FieldType>,
            changedAtBefore: DateTime?,
        ) : this(
            fieldTypesString = fieldTypes.joinToString(",") { it.name },
            changedAtBeforeString = changedAtBefore?.let { ISODateTimeFormat.dateTime().print(it) } ?: "",
        )
    }
}
