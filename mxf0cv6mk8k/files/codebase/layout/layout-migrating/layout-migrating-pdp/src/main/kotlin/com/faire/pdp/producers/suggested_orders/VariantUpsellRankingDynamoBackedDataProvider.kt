package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyNullSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val VARIANT_UPSELL_RANKINGS_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "layout.variant_upsell_rankings",
    partitionKey = "product_token",
    tableNamingSchema = TableNamingSchema.STANDARD,
)

@Singleton
class VariantUpsellRankingDynamoBackedDataProvider @Inject internal constructor(
    private val gson: Gson,
) : DynamoBackedDataProvider<Token<PRODUCT>, VariantUpsellRanking>(
    table = VARIANT_UPSELL_RANKINGS_DYNAMO_ENTRY,
    maximumSize = 15_000L,
    productArea = ProductArea.PRODUCT_PAGE,
) {
    override fun getPartitionAndSortKey(key: Token<PRODUCT>): PartitionKeySortKey = PartitionKeyNullSortKey(key.id)

    override fun convertFromDynamoDBItem(item: DynamoDBItem): VariantUpsellRanking {
        return VariantUpsellRankingItems.fromItem(item, gson)
    }

    override fun convertToDynamoDBAttributes(value: VariantUpsellRanking): Map<String, Any> {
        return VariantUpsellRankingItems.toAttributes(value, gson)
    }

    fun getRanking(productToken: Token<PRODUCT>): VariantUpsellRanking? {
        return get(listOf(productToken))[productToken]
    }
}
