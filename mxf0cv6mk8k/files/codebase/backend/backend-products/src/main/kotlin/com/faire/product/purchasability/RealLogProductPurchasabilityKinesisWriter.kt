// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.purchasability

import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealLogProductPurchasabilityKinesisWriter @Inject constructor(
    private val productPurchasabilityChangeLogKinesisRecorder: ProductPurchasabilityLogKinesisRecorder,
) : LogProductPurchasabilityKinesisWriter {

    override fun logToKinesis(log: LogProductPurchasabilityKinesisWriter.ProductPurchasabilityLog) {
        // Ensure we attempt to add an mdcOp even if the caller did not provide one
        productPurchasabilityChangeLogKinesisRecorder.addRecord(log)
    }
}
