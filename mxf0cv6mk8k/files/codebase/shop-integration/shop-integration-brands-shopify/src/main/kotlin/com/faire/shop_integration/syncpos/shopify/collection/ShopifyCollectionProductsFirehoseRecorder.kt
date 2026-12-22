package com.faire.shop_integration.syncpos.shopify.collection

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductsFirehoseRecorder.ShopifyCollectionProductRecord
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisRecord
import com.graphql.client.shopify.generated.enums.ProductStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import com.faire.shop_integration.proto.ShopifyCollectionProductRecord as ShopifyCollectionProductRecordProto

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PERFORMANCE_TRACKING)

@Singleton
internal class ShopifyCollectionProductsFirehoseRecorder @Inject constructor() :
    BatchedKinesisFirehoseRecorder<ShopifyCollectionProductRecord>(
        DeliveryStreamName.withProduction(SHOPIFY_COLLECTION_PRODUCTS_STREAM),
    ) {

    fun sendToFirehose(productRecords: List<ShopifyCollectionProductRecord>) {
        logger.info("Sending ${productRecords.size} Shopify collection products to Firehose")
        addRecords(productRecords)
    }

    data class ShopifyCollectionProductRecord(
        val collectionId: Long,
        val externalId: String,
        val rank: Int,
        val title: String,
        val descriptionHtml: String,
        val publishedToSalesChannel: Boolean,
        val publishedToShopifyOnlineStore: Boolean,
        val variantInventoryQuantitySum: Int,
        val status: ProductStatus?,
        val productJson: String?,
        val createdAt: Instant,
    ) : KinesisRecord, Wireable<ShopifyCollectionProductRecordProto> {
        override fun toWire(wireAdapter: WireAdapter): ShopifyCollectionProductRecordProto {
            return ShopifyCollectionProductRecordProto(
                collection_id = collectionId,
                external_id = externalId,
                rank = rank,
                title = title,
                description_html = descriptionHtml,
                published_to_sales_channel = publishedToSalesChannel,
                published_to_shopify_online_store = publishedToShopifyOnlineStore,
                variant_inventory_quantity_sum = variantInventoryQuantitySum,
                status = status?.name,
                product_json = productJson,
                created_at = createdAt.toEpochMilli(),
            )
        }
    }

    companion object {
        const val SHOPIFY_COLLECTION_PRODUCTS_STREAM = "production-shopify_collection_products"
    }
}
