// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.events.EventSubscriptionJob
import com.faire.proto.data.EventSubscriptionType

/**
 * Represents a job that subscribes to the back in stock event.
 */
data class BackInStockJob(
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>? = null,
) : EventSubscriptionJob {
    override val type: EventSubscriptionType
        get() = EventSubscriptionType.BACK_IN_STOCK
}
