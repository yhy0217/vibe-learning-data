package com.faire.layout.shop_by_attributes

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyNullSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val SIMILAR_ATTRIBUTE_BRANDS_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "similar_attribute_brands",
    partitionKey = "brand_token",
    tableNamingSchema = TableNamingSchema.LEGACY,
)

private const val BRAND_TOKEN_COLUMN = "similar_brand_tokens"

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class SimilarAttributeBrandsDynamoBackendDataProvider @Inject constructor() :
    DynamoBackedDataProvider<String, List<String>>(
        SIMILAR_ATTRIBUTE_BRANDS_DYNAMO_ENTRY,
        productArea = ProductArea.BRAND_PAGE,
    ) {
    override fun getPartitionAndSortKey(key: String): PartitionKeySortKey {
        return PartitionKeyNullSortKey(key)
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): List<String> {
        return item.get<String>(BRAND_TOKEN_COLUMN)?.split(",") ?: listOf()
    }

    override fun convertToDynamoDBAttributes(value: List<String>): Map<String, Any> {
        return mapOf(BRAND_TOKEN_COLUMN to value.joinToString(","))
    }
}
