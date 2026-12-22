// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.purchasability

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

/**
 * Asynchronously publishes product purchasability updates to kinesis.
 */
internal data class LogProductPurchasabilityJob(
    val productToken: Token<PRODUCT>,
    val enqueuedVersion: Long,
) : MqJob
