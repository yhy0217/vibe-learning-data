// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory.committed_inventory

import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob
import com.faire.product.ProductCreationSource

/**
 * Adjusts inventory based on [adjustments].
 *
 * We use a job for transactional guarantees of not publishing until the transaction completes _and_ for extra
 * monitoring using the `CRITICAL` priority.
 */
data class AdjustProductInventoryJob(
    val idempotenceToken: String,
    val productToken: Token<PRODUCT>,
    val adjustments: List<InventoryServiceClient.OptionAdjustment>,
    val changeSource: ProductCreationSource? = null,
) : MqJob {
    init {
        require(adjustments.isNotEmpty()) { "At least one adjustment must be provided" }
    }
}
