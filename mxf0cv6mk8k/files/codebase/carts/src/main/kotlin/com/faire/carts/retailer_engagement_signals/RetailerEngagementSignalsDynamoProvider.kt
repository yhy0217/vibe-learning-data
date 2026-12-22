package com.faire.carts.retailer_engagement_signals

import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsDynamoProvider.DynamoDBColumns.BRAND_TOKEN
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsDynamoProvider.DynamoDBColumns.CART_TOKEN
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsDynamoProvider.DynamoDBColumns.INTERACTION_COUNT
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsDynamoProvider.DynamoDBColumns.IS_REPEAT_INTERACTION
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsDynamoProvider.DynamoDBColumns.LAST_OCCURRED_AT
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsDynamoProvider.DynamoDBColumns.RETAILER_TOKEN
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsDynamoProvider.DynamoDBColumns.SORT_KEY
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsScanMetric.Labels
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsScanMetric.Result
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDateUtils
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBComparator
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBCondition
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val SORT_KEY_DELIMITER = "#"

private val RETAILER_ENGAGEMENT_SIGNALS_ENTRY = DataSetDynamoEntry(
    tableName = "retailer_engagement_signals",
    partitionKey = RETAILER_TOKEN,
    sortKey = SORT_KEY,
    tableNamingSchema = TableNamingSchema.LEGACY,
)

/**
 * Read-only access to the `retailer_engagement_signals` DynamoDB table, populated hourly by an external
 * data-science pipeline (the `retailer_engagement_signals` DAG). The backend never writes to this table, so
 * [convertToDynamoDBAttributes] exists only to support test seeding.
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class RetailerEngagementSignalsDynamoProvider @Inject constructor() :
    DynamoBackedDataProvider<RetailerEngagementSignalKey, RetailerEngagementSignalValue>(
        RETAILER_ENGAGEMENT_SIGNALS_ENTRY,
    ) {
    private val retailerEngagementSignalsTableName by lazy {
        RETAILER_ENGAGEMENT_SIGNALS_ENTRY.getEnvSpecificTableName(env)
    }

    /** Scans rows whose `last_occurred_at` falls in [occurredAtRange], keeping only each retailer's newest one. */
    fun getNewestOccurredAtByRetailer(occurredAtRange: DateTimeRange): Map<Token<RETAILER>, DateTime> {
        var acceptedCount = 0L
        var droppedCount = 0L
        val newestByRetailer = mutableMapOf<Token<RETAILER>, DateTime>()

        for (item in dynamoDBClient.scan(
            tableName = retailerEngagementSignalsTableName,
            partitionKey = RETAILER_TOKEN,
            sortKey = SORT_KEY,
            scanConditions = listOf(
                DynamoDBCondition.withStrings(
                    attributeName = LAST_OCCURRED_AT,
                    comparator = DynamoDBComparator.BETWEEN,
                    values = listOf(
                        DynamoDateUtils.fromDateTime(occurredAtRange.startDate),
                        DynamoDateUtils.fromDateTime(occurredAtRange.endDate),
                    ),
                ),
            ),
        )) {
            val candidate = parseCandidate(item)
            if (candidate == null) {
                droppedCount++
            } else {
                acceptedCount++
                newestByRetailer.merge(candidate.retailerToken, candidate.lastOccurredAt, ::maxOf)
            }
        }

        if (acceptedCount == 0L && droppedCount == 0L) {
            RetailerEngagementSignalsScanMetric.increment(Labels.RESULT withValue Result.EMPTY_SCAN)
        } else {
            RetailerEngagementSignalsScanMetric.record(acceptedCount, Labels.RESULT withValue Result.ACCEPTED)
            RetailerEngagementSignalsScanMetric.record(droppedCount, Labels.RESULT withValue Result.DROPPED)
        }

        return newestByRetailer
    }

    fun getCandidatesForRetailer(retailerToken: Token<RETAILER>): List<RetailerEngagementSignalCandidate> {
        return dynamoDBClient.query(
            tableName = retailerEngagementSignalsTableName,
            key = DynamoDBKey(partition = RETAILER_TOKEN to retailerToken.id),
        )
            .mapNotNull(::parseCandidate)
            .toList()
    }

    override fun getPartitionAndSortKey(key: RetailerEngagementSignalKey): PartitionKeySortKey {
        return PartitionKeyStringSortKey(
            partitionKey = key.retailerToken.id,
            sortKey = toSortKeyValue(key.actionType, key.entityToken),
        )
    }

    override fun convertToDynamoDBAttributes(value: RetailerEngagementSignalValue): Map<String, Any> {
        return mapOf(
            IS_REPEAT_INTERACTION to value.isRepeatInteraction,
            INTERACTION_COUNT to value.interactionCount,
            LAST_OCCURRED_AT to value.lastOccurredAt,
            BRAND_TOKEN to value.brandToken.id,
            CART_TOKEN to value.cartToken.id,
        )
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): RetailerEngagementSignalValue? {
        val isRepeatInteraction = item.get<Boolean>(IS_REPEAT_INTERACTION) ?: return null
        val interactionCount = item.get<Number>(INTERACTION_COUNT)?.toLong() ?: return null
        val lastOccurredAt = item.getDateTime(LAST_OCCURRED_AT) ?: return null
        val brandToken = item.get<String>(BRAND_TOKEN)?.toToken<BRAND>() ?: return null
        val cartToken = item.get<String>(CART_TOKEN)?.toToken<CART>() ?: return null
        return RetailerEngagementSignalValue(
            isRepeatInteraction = isRepeatInteraction,
            interactionCount = interactionCount,
            lastOccurredAt = lastOccurredAt,
            brandToken = brandToken,
            cartToken = cartToken,
        )
    }

    object DynamoDBColumns {
        const val RETAILER_TOKEN = "retailer_token"
        const val SORT_KEY = "sort_key"
        const val IS_REPEAT_INTERACTION = "is_repeat_interaction"
        const val INTERACTION_COUNT = "interaction_count"
        const val LAST_OCCURRED_AT = "last_occurred_at"
        const val BRAND_TOKEN = "brand_token"
        const val CART_TOKEN = "cart_token"
    }

    private fun parseCandidate(item: DynamoDBItem): RetailerEngagementSignalCandidate? {
        val retailerToken = item.get<String>(RETAILER_TOKEN)?.toToken<RETAILER>() ?: return null
        val (actionType, entityToken) = item.get<String>(SORT_KEY)?.let(::parseSortKeyValue) ?: return null
        val isRepeatInteraction = item.get<Boolean>(IS_REPEAT_INTERACTION) ?: return null
        val interactionCount = item.get<Number>(INTERACTION_COUNT)?.toLong() ?: return null
        val lastOccurredAt = item.getDateTime(LAST_OCCURRED_AT) ?: return null
        val brandToken = item.get<String>(BRAND_TOKEN)?.toToken<BRAND>() ?: return null
        val cartToken = item.get<String>(CART_TOKEN)?.toToken<CART>() ?: return null

        return RetailerEngagementSignalCandidate(
            retailerToken = retailerToken,
            actionType = actionType,
            entityToken = entityToken,
            isRepeatInteraction = isRepeatInteraction,
            interactionCount = interactionCount,
            lastOccurredAt = lastOccurredAt,
            brandToken = brandToken,
            cartToken = cartToken,
        )
    }

    private fun parseSortKeyValue(sortKeyValue: String): Pair<RetailerEngagementActionType, String>? {
        val (actionTypeValue, entityToken) = sortKeyValue.split(SORT_KEY_DELIMITER, limit = 2)
            .takeIf { it.size == 2 } ?: return null
        val actionType = RetailerEngagementActionType.fromDynamoValue(actionTypeValue) ?: return null
        return actionType to entityToken
    }

    private fun toSortKeyValue(actionType: RetailerEngagementActionType, entityToken: String): String {
        return "${actionType.dynamoValue}$SORT_KEY_DELIMITER$entityToken"
    }
}

internal data class RetailerEngagementSignalKey(
    val retailerToken: Token<RETAILER>,
    val actionType: RetailerEngagementActionType,
    val entityToken: String,
)

internal data class RetailerEngagementSignalValue(
    val isRepeatInteraction: Boolean,
    val interactionCount: Long,
    val lastOccurredAt: DateTime,
    val brandToken: Token<BRAND>,
    val cartToken: Token<CART>,
)
