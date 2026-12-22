package com.faire.catalogs.pricing_parity.backfill

import com.faire.core.misk.inject.KAbstractModule

internal object PricingParityBackfillModule : KAbstractModule() {
    override fun configure() {
        install(ProductUniverseProductOptionPricesBackfillModule)
        install(MsrpReviewBackfillModule)
    }
}
