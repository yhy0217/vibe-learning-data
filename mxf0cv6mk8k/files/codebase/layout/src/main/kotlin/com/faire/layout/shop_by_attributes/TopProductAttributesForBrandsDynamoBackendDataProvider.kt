package com.faire.layout.shop_by_attributes

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ApparelAttributeRankingProvider
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyNullSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val TOP_PRODUCT_ATTRIBUTES_FOR_BRANDS_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "top_product_attributes_for_brands",
    partitionKey = "brand_token",
    tableNamingSchema = TableNamingSchema.LEGACY,
)

private const val PRODUCT_ATTRIBUTE_COLUMN = "product_attributes"

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class TopProductAttributesForBrandsDynamoBackendDataProvider @Inject constructor() :
    DynamoBackedDataProvider<String, List<String>>(
        TOP_PRODUCT_ATTRIBUTES_FOR_BRANDS_DYNAMO_ENTRY,
        productArea = ProductArea.BRAND_PAGE,
    ) {
    override fun getPartitionAndSortKey(key: String): PartitionKeySortKey {
        return PartitionKeyNullSortKey(key)
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): List<String> {
        return item.get<String>(PRODUCT_ATTRIBUTE_COLUMN)?.split(",") ?: listOf()
    }

    override fun convertToDynamoDBAttributes(value: List<String>): Map<String, Any> {
        return mapOf(PRODUCT_ATTRIBUTE_COLUMN to value.joinToString(","))
    }

    fun getBrandAttribute(brandToken: String): String? {
        val attributes = get(listOf(brandToken))[brandToken] ?: return null
        return attributes.maxByOrNull { attribute ->
            val attributeNameAndValue = attribute.split(':')
            if (attributeNameAndValue.size == 2) {
                ApparelAttributeRankingProvider.getRanking(attributeNameAndValue[0], attributeNameAndValue[1]) ?: 0
            } else {
                0
            }
        }
    }
}
