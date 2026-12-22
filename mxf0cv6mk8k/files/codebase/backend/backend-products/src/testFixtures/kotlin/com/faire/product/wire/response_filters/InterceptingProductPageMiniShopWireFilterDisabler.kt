// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.wire.response_filters

import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * An implementation of [ProductPageMiniShopWireFilterDisabler] that allows
 * you to intercept when wire filters are disabled by this disabler.
 */
@Singleton
class InterceptingProductPageMiniShopWireFilterDisabler @Inject internal constructor(
    private val realProductPageMiniShopWireFilterDisabler: RealProductPageMiniShopWireFilterDisabler,
) : ProductPageMiniShopWireFilterDisabler, AutoCloseable {
    private var disabledFiltersCount = 0

    override fun shouldDisableWireFilters(): Boolean {
        val realResponse = realProductPageMiniShopWireFilterDisabler.shouldDisableWireFilters()

        if (realResponse) {
            disabledFiltersCount++
        }

        return realResponse
    }

    override fun close() {
        reset()
    }

    fun reset() {
        disabledFiltersCount = 0
    }

    fun wireFiltersWerePartiallyDisabled(): Boolean = disabledFiltersCount > 0
}
