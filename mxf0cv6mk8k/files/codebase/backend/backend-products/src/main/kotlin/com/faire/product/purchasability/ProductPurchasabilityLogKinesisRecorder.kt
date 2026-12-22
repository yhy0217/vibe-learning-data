// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.purchasability

import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.PRODUCT_PURCHASABILITY_LOG
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductPurchasabilityLogKinesisRecorder @Inject internal constructor() :
    BatchedKinesisFirehoseRecorder<LogProductPurchasabilityKinesisWriter.ProductPurchasabilityLog>(
        DeliveryStreamName.withoutEnvironment(PRODUCT_PURCHASABILITY_LOG),
    )
