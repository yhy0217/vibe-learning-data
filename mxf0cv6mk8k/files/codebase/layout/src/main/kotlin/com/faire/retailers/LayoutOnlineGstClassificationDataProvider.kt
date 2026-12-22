package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyNullSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val LAYOUT_ONLINE_GST_CLASSIFICATION_ENTRY = DataSetDynamoEntry(
    tableName = "layout.nux_retailer_online_gst_classification",
    partitionKey = "retailer_token",
    tableNamingSchema = TableNamingSchema.STANDARD,
)

private const val GOOGLE_STORE_TYPE_COLUMN = "google_store_type"

/**
 * Layout-local projection of the canonical Google Store Type produced by the online classifier,
 * populated by [com.faire.retailers.events.LayoutOnlineGstClassificationProjectionConsumer]
 * from the change stream of `backend.nux_retailer_online_gst_classification_v2`.
 *
 * Lean schema: hash key `retailer_token`, single attribute `google_store_type`. The presence of a
 * row means layout has a usable canonical GST for that retailer; rows are deleted by the consumer
 * when the upstream classification produces no canonical mapping (so [getGoogleStoreType] cleanly
 * returns `null` in that case).
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_STYLE_QUIZ)
internal class LayoutOnlineGstClassificationDataProvider @Inject internal constructor() :
    DynamoBackedDataProvider<Token<RETAILER>, String>(LAYOUT_ONLINE_GST_CLASSIFICATION_ENTRY) {
    override fun getPartitionAndSortKey(key: Token<RETAILER>): PartitionKeySortKey {
        return PartitionKeyNullSortKey(partitionKey = key.id)
    }

    override fun convertToDynamoDBAttributes(value: String): Map<String, Any> {
        return mapOf(GOOGLE_STORE_TYPE_COLUMN to value)
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): String? {
        return item.get<String>(GOOGLE_STORE_TYPE_COLUMN)
    }

    fun getGoogleStoreType(retailerToken: Token<RETAILER>): String? {
        return get(setOf(retailerToken))[retailerToken]
    }

    /** Used by the projection consumer; not part of the read path. */
    fun put(retailerToken: Token<RETAILER>, googleStoreType: String) {
        putItem(retailerToken, googleStoreType)
        invalidate(retailerToken)
    }

    /** Used by the projection consumer; not part of the read path. */
    fun delete(retailerToken: Token<RETAILER>) {
        dynamoDBClient.deleteItem(
            tableName = getTableName(),
            key = toDynamoDbKey(getPartitionAndSortKey(retailerToken)),
        )
        invalidate(retailerToken)
    }
}
