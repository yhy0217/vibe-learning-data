// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides the ability to force replicate products during event consumption.
 */
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@Singleton
class ForceProductReplicationForDataReplicationHelper @Inject internal constructor(
    ensureProductReplicationFromCatalogsServiceProvider: Provider<EnsureProductReplicationFromCatalogsService>,
) {
    private val ensureProductReplicationFromCatalogsService by lazy {
        ensureProductReplicationFromCatalogsServiceProvider.get()
    }

    fun <EVENT : CatalogsEvent> forceReplicateProducts(
        events: List<EVENT>,
        getProductToken: (EVENT) -> Token<PRODUCT>,
    ) {
        val productTokens = events.mapToSet { getProductToken(it) }

        // In order to ensure that we can sync the [events], we forcibly synchronize the products. Most usages of this class
        // require this because they do not use lazy JOINs on tokens.
        // Given this use case, if we do not force replication but let failures progress and retry specific events.
        ensureProductReplicationFromCatalogsService.checkAndAttemptProductsReplication(productTokens)
    }
}
