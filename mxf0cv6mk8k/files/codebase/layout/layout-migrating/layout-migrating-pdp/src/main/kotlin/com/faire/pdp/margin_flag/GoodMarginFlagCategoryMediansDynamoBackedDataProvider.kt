package com.faire.pdp.margin_flag

import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PEER_MEDIAN_PCT = "peer_median_pct"
private const val PEER_LEVEL = "peer_level"
private const val PEER_CATEGORY_NAME = "peer_category_name"

private val GOOD_MARGIN_FLAG_CATEGORY_MEDIANS_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "shared.good_margin_flag_category_medians",
    partitionKey = "category_path",
    sortKey = "market",
    tableNamingSchema = TableNamingSchema.STANDARD,
)

/** Key of `shared.good_margin_flag_category_medians`. */
internal data class GoodMarginFlagCategoryMedianKey(val categoryPath: String, val market: String)

/** Reads `shared.good_margin_flag_category_medians`. A row missing any value converts to no median. */
@Singleton
internal class GoodMarginFlagCategoryMediansDynamoBackedDataProvider @Inject constructor() :
    DynamoBackedDataProvider<GoodMarginFlagCategoryMedianKey, GoodMarginFlagCategoryMedian>(
        table = GOOD_MARGIN_FLAG_CATEGORY_MEDIANS_DYNAMO_ENTRY,
        maximumSize = 10_000L,
    ),
    GoodMarginFlagCategoryMedianStore {
    override fun get(categoryPath: String, market: GoodMarginFlagMarket): GoodMarginFlagCategoryMedian? {
        val key = GoodMarginFlagCategoryMedianKey(categoryPath = categoryPath, market = market.name)
        return get(listOf(key))[key]
    }

    override fun getPartitionAndSortKey(key: GoodMarginFlagCategoryMedianKey): PartitionKeyStringSortKey =
        PartitionKeyStringSortKey(partitionKey = key.categoryPath, sortKey = key.market)

    override fun convertFromDynamoDBItem(item: DynamoDBItem): GoodMarginFlagCategoryMedian? {
        return GoodMarginFlagCategoryMedian(
            peerMedianPct = item.getDouble(PEER_MEDIAN_PCT) ?: return null,
            peerLevel = item.getString(PEER_LEVEL) ?: return null,
            peerCategoryName = item.getString(PEER_CATEGORY_NAME) ?: return null,
        )
    }

    override fun convertToDynamoDBAttributes(value: GoodMarginFlagCategoryMedian): Map<String, Any> =
        mapOf(
            PEER_MEDIAN_PCT to value.peerMedianPct,
            PEER_LEVEL to value.peerLevel,
            PEER_CATEGORY_NAME to value.peerCategoryName,
        )
}
