package com.faire.layout.homepage.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedWithQueryDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TABLE_NAME = "top_selling_products_hp"
private const val PARTITION_KEY = "geo_path_identifier"
private const val SORT_KEY = "rnk"

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class TopSellingHomepageProductImageDynamoProvider @Inject constructor() :
    DynamoBackedWithQueryDataProvider<String, Number, TopSellingProductImage>(
        table = DataSetDynamoEntry(
            tableName = TABLE_NAME,
            partitionKey = PARTITION_KEY,
            sortKey = SORT_KEY,
            sortKeyType = DynamoDBSortKeyType.NUMBER,
            tableNamingSchema = TableNamingSchema.LEGACY,
        ),
    ) {

    override fun getPartitionKey(key: String): PartitionKey {
        return PartitionKey(key)
    }

    override fun getSortKey(key: Number): String? {
        return key.toString()
    }

    override fun getPartitionAndSortKey(key: Pair<String, Number>): PartitionKeySortKey {
        return PartitionKeySortKey.PartitionKeyNumberSortKey(
            partitionKey = getPartitionKey(key.first).partitionKey,
            sortKey = key.second,
        )
    }

    override fun convertToDynamoDBAttributes(value: TopSellingProductImage): Map<String, Any> {
        return mapOf(
            ColumnNames.PRODUCT_TOKEN to value.productToken,
            ColumnNames.IMAGE_URL to value.imageUrl,
        )
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): TopSellingProductImage? {
        val productToken = item.getString(ColumnNames.PRODUCT_TOKEN) ?: return null
        val imageUrl = item.getString(ColumnNames.IMAGE_URL) ?: return null

        return TopSellingProductImage(
            productToken = productToken,
            imageUrl = imageUrl,
        )
    }

    private object ColumnNames {
        const val PRODUCT_TOKEN = "product_token"
        const val IMAGE_URL = "image_url"
    }
}

internal data class TopSellingProductImage(
    val productToken: String,
    val imageUrl: String,
)
