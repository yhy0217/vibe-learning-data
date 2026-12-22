package com.faire.layout_compiler

import com.faire.common.mapToSet
import com.faire.core.env.ServiceName
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout_compiler.ComponentDisplayPage.CATEGORY_PAGE
import com.faire.layout_compiler.ComponentDisplayPage.FAIRE_MARKET_HOMEPAGE_V2
import com.faire.layout_compiler.ComponentDisplayPage.HOMEPAGE
import com.faire.layout_compiler.ComponentDisplayPage.LOGGED_OUT_CATEGORY_PAGE
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Key
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Value
import com.faire.proto.data.LayoutElement
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyNullSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Period
import java.time.Duration

private const val MAX_BATCH_PUT_COUNT = 500
private const val EXPIRATION_AFTER_DYNAMO_COLUMN = "expiration_after"
private const val SECONDARY_IDENTIFIERS_DYNAMO_COLUMN = "secondary_identifiers"
private const val SECONDARY_IDENTIFIERS_LIST_MARKER = "SECONDARY_IDENTIFIERS_LIST_MARKER"

// this should never be reached, its a limit just to be safe
private const val MAXIMUM_ELEMENTS_TO_QUERY = 10_000

private const val HIGH_EXPECTED_ELEMENTS_COUNT = 1
private const val LOW_EXPECTED_ELEMENTS_COUNT = 0

// 50KB threshold for warning about large recommender data
private const val LARGE_RECOMMENDER_DATA_THRESHOLD_BYTES = 50_000

// Only these display pages support secondary identifiers (e.g., category slug).
// For other pages, secondary identifier is forced to null to prevent accidental misuse.
private val COMPONENT_DISPLAY_PAGES_SUPPORTING_SECONDARY_IDENTIFIER = setOf(
    CATEGORY_PAGE,
    LOGGED_OUT_CATEGORY_PAGE,
)

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
class ComponentRecommenderDataDynamoProvider @Inject internal constructor(
    private val clock: Clock,
    serviceName: ServiceName,
    private val gson: Gson,
) : DynamoBackedDataProvider<
    Key,
    Value,
    >(
    DataSetDynamoEntry(
        tableName = when (serviceName.serviceName) {
            "layout" -> "layout.$RECOMMENDER_DATA_TABLE_NAME"
            "backend" -> "backend.$RECOMMENDER_DATA_TABLE_NAME"
            else ->
                throw IllegalStateException("Unsupported service for ComponentRecommenderDataDynamoProvider: ${serviceName.serviceName}")
        },
        partitionKey = RECOMMENDER_DATA_PARTITION_KEY,
        tableNamingSchema = TableNamingSchema.STANDARD,
    ),
    expireAfter = Duration.ofHours(1),
) {
    override fun getPartitionAndSortKey(key: Key): PartitionKeySortKey {
        return PartitionKeyNullSortKey("${key.identifier}#${key.displayPage}#${key.secondaryIdentifier}_component_v1")
    }

    override fun convertToDynamoDBAttributes(value: Value): Map<String, Any> {
        val result = mutableMapOf<String, Any>()
        result[EXPIRATION_AFTER_DYNAMO_COLUMN] = (value.updatedAt + Period.days(60)).millis / 1000 // In seconds
        result[UPDATED_AT_COLUMN] = value.updatedAt.millis

        for ((recommenderClassName, dataList) in value.recommenderDataByClassName) {
            if (dataList.isEmpty()) continue

            // Serialize the list directly as JSON
            result[recommenderClassName] = gson.toJson(dataList)
        }

        if (value.secondaryIdentifiers != null) {
            result[SECONDARY_IDENTIFIERS_DYNAMO_COLUMN] = value.secondaryIdentifiers
        }

        return result
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): Value? {
        val updatedAtMillis = item.getLong(UPDATED_AT_COLUMN) ?: return null

        val recommenderDataByClassName: Map<String, List<RecommenderData>> = item.getAttributes()
            .filterKeys { key ->
                key != EXPIRATION_AFTER_DYNAMO_COLUMN &&
                    key != UPDATED_AT_COLUMN &&
                    key != SECONDARY_IDENTIFIERS_DYNAMO_COLUMN
            }
            .mapNotNull { (recommenderClassName, jsonString) ->
                // RecommenderFailureIsolator logs + counts the failure and returns null, so
                // mapNotNull filters this entry out rather than failing the entire item.
                RecommenderFailureIsolator.runOrNull(recommenderClassName, RecommenderStep.RECOMMENDER_DATA_DESERIALIZE) {
                    // TypeAdapter handles deserializing RecommenderData interface via recommenderClassName
                    val listType = TypeToken.getParameterized(
                        List::class.java,
                        RecommenderData::class.java,
                    ).type

                    // Deserialize the JSON directly to List<RecommenderData>, filtering out nulls
                    val dataList = gson.fromJson<List<RecommenderData?>>(jsonString as String, listType).filterNotNull()
                    if (dataList.isEmpty()) return@runOrNull null

                    recommenderClassName to dataList
                }
            }
            .toMap()

        return Value(
            recommenderDataByClassName = recommenderDataByClassName,
            updatedAt = DateTime(updatedAtMillis),
            secondaryIdentifiers = item.get<Set<String>>(SECONDARY_IDENTIFIERS_DYNAMO_COLUMN),
        )
    }

    /**
     * For specific uses only. Prefer to use list.
     */
    fun get(key: Key): Value? {
        return get(listOf(key))
            .values.singleOrNull()
    }

    fun list(
        identifier: String,
        displayPage: ComponentDisplayPage,
        secondaryIdentifier: String? = null,
        platforms: Set<ComponentPlatform?>,
    ): List<RecommenderData> {
        val keys = buildKeysForList(identifier, displayPage, secondaryIdentifier)

        val all = get(keys)

        val els = all.values
            .asSequence()
            .flatMap { it.recommenderDataByClassName.values }
            .flatten()
            .filterNotNull()
            .filter { element ->
                (element !is RecommenderDataWithPlatform || platforms.contains(element.platform))
            }
            // Rank asc for homepage and desc otherwise. This is temporary and can be removed after dynamic ranking.
            .sortedByDescending { element ->
                if (element is RecommenderDataWithPriority) {
                    element.priority?.times(
                        if (displayPage in setOf(HOMEPAGE, FAIRE_MARKET_HOMEPAGE_V2)) {
                            -1
                        } else {
                            1
                        },
                    )
                } else {
                    null
                }
            }
            .take(MAXIMUM_ELEMENTS_TO_QUERY)
            .map { it.withLayoutElementTiles() }
            .toList()

        maybeLogUnexpectedLowElementSize(
            displayPage = displayPage,
            data = els,
            identifier = identifier,
            message = "Fetching a smaller than expected number of elements",
        )

        return els
    }

    // TODO: Once layoutElement is fully deprecated, remove this transformation logic
    private fun RecommenderData.withLayoutElementTiles(): RecommenderData =
        if (this is LayoutElementRecommenderDataInterface) {
            layoutElement.toLayoutElementRecommenderData()
        } else {
            this
        }

    fun listLayoutElements(
        identifier: String,
        displayPage: LayoutElement.DisplayPage,
        secondaryIdentifier: String? = null,
        platforms: Set<LayoutElement.Platform?>,
    ): List<LayoutElement> {
        return list(
            identifier = identifier,
            displayPage = displayPage.toComponentDisplayPage(),
            secondaryIdentifier = secondaryIdentifier,
            platforms = setOf(null) + platforms.mapNotNull { it?.toComponentPlatform() },
        ).asSequence()
            .filterIsInstance<LayoutElementRecommenderDataInterface>()
            .map { it.layoutElement }
            .toList()
    }

    /**
     * Stores recommender data, completely replacing any existing data for the given identifier and display page.
     * Use [merge] if you want to update specific recommenders without removing others.
     */
    fun store(
        identifier: String,
        displayPage: ComponentDisplayPage,
        dataByRecommender: Map<String, List<RecommenderData>>,
    ) {
        maybeLogUnexpectedLowElementSize(
            displayPage = displayPage,
            data = dataByRecommender.values.flatten(),
            identifier = identifier,
            message = "Storing a smaller than expected number of elements",
        )

        val now = clock.currentDateTime()
        val groups = prepareGroups(identifier, displayPage, dataByRecommender)

        put(groups.mapValues { Value(it.value, now) })
        maybeUpdateSecondaryIdentifierList(identifier, displayPage, groups.keys, isMergeProcess = false)
    }

    /**
     * Updates specific recommenders without removing others.
     * If a recommender is not present, it will be added. If present, it will be updated.
     * Use [store] to completely replace all recommenders.
     */
    fun merge(
        identifier: String,
        displayPage: ComponentDisplayPage,
        dataByRecommender: Map<String, List<RecommenderData>>,
    ) {
        val now = clock.currentDateTime()
        val groups = prepareGroups(identifier, displayPage, dataByRecommender)

        for ((key, groupedData) in groups) {
            update(key, Value(groupedData, now))
        }
        maybeUpdateSecondaryIdentifierList(identifier, displayPage, groups.keys, isMergeProcess = true)
    }

    /**
     * For specific uses only. Prefer to use store or merge.
     */
    fun put(key: Key, value: Value) {
        put(mapOf(Pair(key, value)))
    }

    private fun put(items: Map<Key, Value>) {
        val failedKeys = mutableSetOf<Key>()

        items.entries.chunked(MAX_BATCH_PUT_COUNT) { entries ->
            val convertedEntries = entries.map { (key, value) ->
                Triple(key, getDynamoDBKey(key), convertToDynamoDBAttributes(value))
            }

            val keyToAttrs = convertedEntries.map { (key, _, attrs) -> key to attrs }

            try {
                dynamoDBClient.batchPutItems(
                    tableName = getTableName(),
                    entries = convertedEntries.associate { (_, dynamoKey, attributes) ->
                        Pair(dynamoKey, attributes)
                    },
                    // We prefer to fail if any put operations fail, layout generation job will be retried
                    unprocessedCallback = { throw IllegalStateException("Unprocessed recommenderData in Dynamo") },
                )
                // Log warning after successful write if data was large (prevents duplicate log in error case)
                maybeLogRecommenderDataSizeWarn(keyToAttrs)
            } catch (e: Exception) {
                if (e.isItemSizeExceededException()) {
                    logRecommenderDataSizeError(keyToAttrs)
                    failedKeys.addAll(entries.map { it.key })
                } else {
                    throw e
                }
            }
        }

        // Only invalidate keys that were successfully written
        invalidateAll(items.keys - failedKeys)
    }

    private fun update(key: Key, value: Value) {
        // Convert to DynamoDB attributes first so we can reuse for size logging
        val attributes = convertToDynamoDBAttributes(value)
        val keyToAttrs = listOf(key to attributes)

        try {
            dynamoDBClient.updateItem(
                tableName = getTableName(),
                key = getDynamoDBKey(key),
                attributes = attributes,
            )
            // Only invalidate if update succeeded
            invalidate(key)
            // Log warning after successful write if data was large (prevents duplicate log in error case)
            maybeLogRecommenderDataSizeWarn(keyToAttrs)
        } catch (e: Exception) {
            if (e.isItemSizeExceededException()) {
                logRecommenderDataSizeError(keyToAttrs)
                // Don't invalidate - write failed, cache still valid
            } else {
                throw e
            }
        }
    }

    private fun buildSizeLogMetadata(entries: List<Pair<Key, Map<String, Any>>>): Map<String, Any> {
        val top10Entries = entries
            .asSequence()
            .map { (key, attributes) ->
                val sizesByRecommender = attributes.entries
                    .asSequence()
                    .filter { attribute ->
                        attribute.key != EXPIRATION_AFTER_DYNAMO_COLUMN &&
                            attribute.key != UPDATED_AT_COLUMN
                    }
                    .associate { attribute ->
                        attribute.key to ((attribute.value as? String)?.length ?: 0)
                    }
                val totalSize = sizesByRecommender.values.sum()

                totalSize to mapOf(
                    "identifier" to key.identifier,
                    "displayPage" to key.displayPage.name,
                    "secondaryIdentifier" to (key.secondaryIdentifier ?: "null"),
                    "totalSizeBytes" to totalSize,
                    "recommenderCount" to sizesByRecommender.size,
                    "top10RecommendersBySize" to sizesByRecommender.entries
                        .asSequence()
                        .sortedByDescending { it.value }
                        .take(10)
                        .associate { it.key to it.value },
                )
            }
            .sortedByDescending { (totalSize, _) -> totalSize }
            .take(10)
            .map { (_, metadata) -> metadata }
            .toList()

        return mapOf(
            "batchSize" to entries.size,
            "top10LargestEntries" to top10Entries,
        )
    }

    private fun maybeLogRecommenderDataSizeWarn(entries: List<Pair<Key, Map<String, Any>>>) {
        val hasLargeEntry = entries.any { (_, attributes) ->
            val totalSize = attributes
                .filterKeys { it != EXPIRATION_AFTER_DYNAMO_COLUMN && it != UPDATED_AT_COLUMN }
                .values.sumOf { (it as? String)?.length ?: 0 }
            totalSize > LARGE_RECOMMENDER_DATA_THRESHOLD_BYTES
        }
        if (!hasLargeEntry) return

        logger.warn(
            message = "DynamoDB large batch write detected",
            metadata = buildSizeLogMetadata(entries),
        )
    }

    private fun logRecommenderDataSizeError(entries: List<Pair<Key, Map<String, Any>>>) {
        logger.error(
            message = "DynamoDB batch write failed - item size limit exceeded",
            metadata = buildSizeLogMetadata(entries),
        )
    }

    private fun Exception.isItemSizeExceededException(): Boolean {
        // DynamoDbException with "Item size has exceeded the maximum allowed size"
        return message?.contains("Item size", ignoreCase = true) == true ||
            cause?.message?.contains("Item size", ignoreCase = true) == true
    }

    private fun delete(keys: List<Key>) {
        for (key in keys) {
            dynamoDBClient.deleteItem(
                tableName = getTableName(),
                key = getDynamoDBKey(key),
            )
        }
        invalidateAll(keys)
    }

    private fun prepareGroups(
        identifier: String,
        displayPage: ComponentDisplayPage,
        dataByRecommender: Map<String, List<RecommenderData>>,
    ): Map<Key, Map<String, List<RecommenderData>>> {
        val allItems = dataByRecommender.flatMap { (recommenderClassName, dataList) ->
            dataList.map { recommenderClassName to it }
        }

        return allItems.groupBy { (_, data) ->
            val secondaryId = if (displayPage in COMPONENT_DISPLAY_PAGES_SUPPORTING_SECONDARY_IDENTIFIER) {
                (data as? RecommenderDataWithSecondaryIdentifier)?.secondaryIdentifier
            } else {
                null
            }
            Key(identifier, displayPage, secondaryId)
        }.mapValues { (_, items) ->
            items.groupBy({ it.first }, { it.second })
        }
    }

    /**
     * Tracks secondary identifiers and cleans up stale ones.
     * For pages that don't support secondary identifiers (homepage, product page, etc.),
     * handles the edge case of empty store by deleting existing data.
     */
    private fun maybeUpdateSecondaryIdentifierList(
        identifier: String,
        displayPage: ComponentDisplayPage,
        keys: Set<Key>,
        isMergeProcess: Boolean,
    ) {
        // For non-category pages, handle empty store by deleting existing data
        if (displayPage !in COMPONENT_DISPLAY_PAGES_SUPPORTING_SECONDARY_IDENTIFIER) {
            if (!isMergeProcess && keys.isEmpty()) {
                delete(listOf(Key(identifier, displayPage, null)))
            }
            return
        }

        // For category pages, always run tracking logic (matching V2 behavior)
        val currentIdentifiers = get(
            Key(
                identifier,
                displayPage,
                SECONDARY_IDENTIFIERS_LIST_MARKER,
            ),
        )?.secondaryIdentifiers ?: setOf()

        val newIdentifiers = if (!isMergeProcess) {
            keys.mapToSet { it.secondaryIdentifier ?: "null" }
        } else {
            keys.mapToSet { it.secondaryIdentifier ?: "null" } + currentIdentifiers
        }

        val deleteIdentifiers = if (newIdentifiers.isEmpty()) {
            currentIdentifiers + SECONDARY_IDENTIFIERS_LIST_MARKER
        } else {
            currentIdentifiers - newIdentifiers
        }

        delete(
            deleteIdentifiers.map {
                if (it == "null") Key(identifier, displayPage) else Key(identifier, displayPage, it)
            },
        )

        if (newIdentifiers.isNotEmpty() && newIdentifiers != currentIdentifiers) {
            put(
                key = Key(identifier, displayPage, SECONDARY_IDENTIFIERS_LIST_MARKER),
                value = Value(mapOf(), clock.currentDateTime(), newIdentifiers),
            )
        }
    }

    private fun getDynamoDBKey(key: Key): DynamoDBKey {
        val partitionKeySortKey = getPartitionAndSortKey(key)
        return table.getDynamoDBKey(
            partitionValue = partitionKeySortKey.partitionKey,
            sortValue = partitionKeySortKey.sortKey,
        )
    }

    private fun buildKeysForList(
        identifier: String,
        displayPage: ComponentDisplayPage,
        secondaryIdentifier: String?,
    ): List<Key> {
        val identifiers = setOf(identifier, GLOBAL)
        return if (secondaryIdentifier != null) {
            identifiers.map { Key(it, displayPage, secondaryIdentifier) } +
                identifiers.map { Key(it, displayPage, null) }
        } else {
            identifiers.map { Key(it, displayPage, null) }
        }
    }

    private fun maybeLogUnexpectedLowElementSize(
        displayPage: ComponentDisplayPage,
        data: List<RecommenderData>,
        identifier: String,
        message: String,
    ) {
        val minimumExpectedElements = if (displayPage in listOf(HOMEPAGE, FAIRE_MARKET_HOMEPAGE_V2)) {
            HIGH_EXPECTED_ELEMENTS_COUNT
        } else {
            LOW_EXPECTED_ELEMENTS_COUNT
        }

        if (data.size < minimumExpectedElements) {
            logger.warn(
                message = message,
                metadata = mapOf(
                    "displayPage" to displayPage,
                    "identifier" to identifier,
                    "recommenderDataTypes" to data.mapToSet { it::class.simpleName ?: "Unknown" },
                    "recommenderDataListSize" to data.size,
                ),
            )
        }
    }

    /**
     * Key for recommender data provider.
     */
    data class Key(
        val identifier: String,
        val displayPage: ComponentDisplayPage,
        val secondaryIdentifier: String? = null,
    )

    /**
     * Value for recommender data provider.
     * Deserialization of RecommenderData is handled by [RecommenderDataTypeAdapter] which uses
     * the recommenderClassName field to determine the concrete type.
     */
    data class Value(
        // Keep RecommenderData? to allow for graceful handling of deserialization failures
        val recommenderDataByClassName: Map<String, List<RecommenderData?>>,
        val updatedAt: DateTime,
        val secondaryIdentifiers: Set<String>? = null,
    )

    companion object {
        const val RECOMMENDER_DATA_TABLE_NAME = "recommender_data"
        const val RECOMMENDER_DATA_PARTITION_KEY = "identifier"

        private const val UPDATED_AT_COLUMN = "updated_at"
        const val GLOBAL = "global"
    }
}
