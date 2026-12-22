// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.purchasability

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.LoggingMdc
import com.faire.vendor.amazon.KinesisRecord
import java.time.Instant
import com.faire.product.proto.ProductPurchasabilityLog as ProductPurchasabilityLogProto

interface LogProductPurchasabilityKinesisWriter {
    fun logToKinesis(log: ProductPurchasabilityLog)

    /**
     * Represents a log entry for product purchasability to be send to kinesis for data analysis.
     */
    data class ProductPurchasabilityLog(
        val productToken: String,
        val version: Long,
        val isPurchasable: Boolean,
        val createdAt: Instant,
        val mdcOp: String? = LoggingMdc.operationId(),
    ) : KinesisRecord, Wireable<ProductPurchasabilityLogProto> {
        override fun toWire(wireAdapter: WireAdapter): ProductPurchasabilityLogProto {
            return ProductPurchasabilityLogProto(
                product_token = productToken,
                version = version,
                is_purchasable = isPurchasable,
                created_at = createdAt.toEpochMilli(),
                mdc_op = mdcOp,
            )
        }
    }
}
