package com.faire.pdp.margin_flag

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IS_EXCLUDED = "is_excluded"

private val GOOD_MARGIN_FLAG_OPTIONS_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "shared.good_margin_flag_options",
    partitionKey = "product_option_token",
    tableNamingSchema = TableNamingSchema.STANDARD,
)

/** Cached so that the common case, an option with no row, is not re-read from Dynamo on every PDP view. */
internal data class GoodMarginFlagOptionExclusion(val isExcluded: Boolean)

/**
 * Reads `shared.good_margin_flag_options`, which holds one row per excluded option. An option with no row is not
 * excluded, so absent rows convert to a cached `isExcluded = false`; a failed read leaves the option out of the
 * result instead, which [isExcluded] reports as unavailable.
 */
@Singleton
internal class GoodMarginFlagExcludedOptionsDynamoBackedDataProvider @Inject constructor() :
    DynamoBackedDataProvider<Token<PRODUCT_OPTION>, GoodMarginFlagOptionExclusion>(
        table = GOOD_MARGIN_FLAG_OPTIONS_DYNAMO_ENTRY,
        maximumSize = 20_000L,
    ),
    GoodMarginFlagExcludedOptionsStore {
    override fun isExcluded(optionToken: Token<PRODUCT_OPTION>): Boolean? {
        return get(listOf(optionToken))[optionToken]?.isExcluded
    }

    override fun getPartitionAndSortKey(key: Token<PRODUCT_OPTION>): PartitionKeyStringSortKey =
        PartitionKeyStringSortKey(partitionKey = key.id, sortKey = null)

    override fun convertFromDynamoDBItem(item: DynamoDBItem): GoodMarginFlagOptionExclusion =
        GoodMarginFlagOptionExclusion(isExcluded = item.getBoolean(IS_EXCLUDED) == true)

    override fun convertToDynamoDBAttributes(value: GoodMarginFlagOptionExclusion): Map<String, Any> =
        mapOf(IS_EXCLUDED to value.isExcluded)
}
