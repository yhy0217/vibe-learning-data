package com.faire.layout.data_providers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider.TrendingC3sByC2Key
import com.faire.recommendations.TrendingCategoryHelper
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val TRENDING_C3S_BY_C2_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "trending_c3s_by_c2",
    partitionKey = "retailer_token",
    sortKey = "path_identifier",
    tableNamingSchema = TableNamingSchema.LEGACY,
)

private const val PATH_IDENTIFIERS_COLUMN = "path_identifiers"
private const val DEFAULT_RETAILER_TOKEN = "default"

/**
 * The trending_c3s_by_c2 dynamo table stores the trending c3s given retailer token and c2 path identifiers.
 * All retailers + all c2s' trending c3s are pretty large. Thus, we decided to store the most common c3 rankings by c2
 * (where we set the retailer token as "default") and then have a lookup for retailers that are different,
 * that's why if personalizedTrendingC3s is null or empty, we fall back to personalizedAndDefaultTrendingC3s->defaultKey
 */

@Singleton
@TagProductArea(ProductArea.CATEGORY_RESULTS)
class TrendingC3sByC2DynamoBackedDataProvider @Inject internal constructor(
    private val trendingCategoryHelper: TrendingCategoryHelper,
) : DynamoBackedDataProvider<TrendingC3sByC2Key, List<String>>(
    TRENDING_C3S_BY_C2_DYNAMO_ENTRY,
    productArea = ProductArea.CATEGORY_RESULTS,
) {

    override fun getPartitionAndSortKey(key: TrendingC3sByC2Key): PartitionKeySortKey {
        return PartitionKeyStringSortKey(key.retailerToken, key.pathIdentifier)
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): List<String> {
        return item.get(PATH_IDENTIFIERS_COLUMN) ?: listOf()
    }

    override fun convertToDynamoDBAttributes(value: List<String>): Map<String, Any> {
        return mapOf(PATH_IDENTIFIERS_COLUMN to value)
    }

    // TODO(alex-liao): investigate getting rid of the need for this
    fun getTrendingC3sByC2WithoutFiltering(retailerToken: String?, pathIdentifier: String): List<String> {
        val key = retailerToken?.let { TrendingC3sByC2Key(retailerToken, pathIdentifier) }
        val defaultKey = TrendingC3sByC2Key(DEFAULT_RETAILER_TOKEN, pathIdentifier)

        val personalizedAndDefaultTrendingC3s = get(listOfNotNull(key, defaultKey))
        val personalizedTrendingC3s = personalizedAndDefaultTrendingC3s[key]
        return if (personalizedTrendingC3s.isNullOrEmpty()) {
            personalizedAndDefaultTrendingC3s[defaultKey] ?: listOf()
        } else {
            personalizedTrendingC3s
        }
    }

    fun getTrendingC3sByC2(retailerToken: String?, pathIdentifier: String): List<String> {
        return trendingCategoryHelper.filterByVisibility(
            retailerToken = retailerToken,
            parentToChildrenMap = mapOf(
                pathIdentifier to getTrendingC3sByC2WithoutFiltering(
                    retailerToken,
                    pathIdentifier,
                ),
            ),
            getVisibleNodes = trendingCategoryHelper::getDirectChildren,
        ).values.flatten()
    }

    data class TrendingC3sByC2Key(
        val retailerToken: String,
        val pathIdentifier: String,
    )
}
