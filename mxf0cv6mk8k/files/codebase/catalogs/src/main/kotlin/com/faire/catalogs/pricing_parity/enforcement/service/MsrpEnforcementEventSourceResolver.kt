package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource

internal object MsrpEnforcementEventSourceResolver {
    fun resolveForBrazeJob(source: ProductUniverseProductOptionPriceSource?): ProductUniverseProductOptionPriceSource {
        return source ?: ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
    }
}
