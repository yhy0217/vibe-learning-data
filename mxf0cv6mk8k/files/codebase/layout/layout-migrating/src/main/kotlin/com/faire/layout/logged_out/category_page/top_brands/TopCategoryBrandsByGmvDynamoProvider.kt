package com.faire.layout.logged_out.category_page.top_brands

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TABLE_NAME = "layout.top_category_brands_by_gmv"
private const val PARTITION_KEY = "category_path_identifier"
private const val SORT_KEY = "locale_key"

private const val CATEGORY_LEVEL_COLUMN = "category_level"
private const val RANKED_BRAND_TOKENS_COLUMN = "ranked_brand_tokens"
private const val CURATED_BRAND_TOKENS_COLUMN = "curated_brand_tokens"

private val TOP_CATEGORY_BRANDS_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = TABLE_NAME,
    partitionKey = PARTITION_KEY,
    sortKey = SORT_KEY,
    tableNamingSchema = TableNamingSchema.STANDARD,
)

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class TopCategoryBrandsByGmvDynamoProvider @Inject constructor() :
    DynamoBackedDataProvider<TopCategoryBrandsByGmvKey, TopCategoryBrandsByGmvValue>(
        TOP_CATEGORY_BRANDS_DYNAMO_ENTRY,
    ) {
    override fun getPartitionAndSortKey(key: TopCategoryBrandsByGmvKey): PartitionKeySortKey {
        return PartitionKeyStringSortKey(
            partitionKey = key.categoryPathIdentifier,
            sortKey = key.localeKey,
        )
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): TopCategoryBrandsByGmvValue {
        return TopCategoryBrandsByGmvValue(
            categoryLevel = item.getLong(CATEGORY_LEVEL_COLUMN)?.toInt(),
            rankedBrandTokens = item.get(RANKED_BRAND_TOKENS_COLUMN) ?: listOf(),
            curatedBrandTokens = item.get(CURATED_BRAND_TOKENS_COLUMN) ?: listOf(),
        )
    }

    override fun convertToDynamoDBAttributes(value: TopCategoryBrandsByGmvValue): Map<String, Any> {
        return mapOf(
            RANKED_BRAND_TOKENS_COLUMN to value.rankedBrandTokens,
            CURATED_BRAND_TOKENS_COLUMN to value.curatedBrandTokens,
        ) + listOfNotNull(
            value.categoryLevel?.let { CATEGORY_LEVEL_COLUMN to it },
        ).toMap()
    }

    fun get(
        categoryPathIdentifier: String,
        localeKey: String,
    ): TopCategoryBrandsByGmvValue? {
        val key = TopCategoryBrandsByGmvKey(
            categoryPathIdentifier = categoryPathIdentifier,
            localeKey = localeKey,
        )
        return get(listOf(key))[key]
    }
}

data class TopCategoryBrandsByGmvKey(
    val categoryPathIdentifier: String,
    val localeKey: String,
)

data class TopCategoryBrandsByGmvValue(
    val categoryLevel: Int?,
    val rankedBrandTokens: List<String>,
    val curatedBrandTokens: List<String>,
)
