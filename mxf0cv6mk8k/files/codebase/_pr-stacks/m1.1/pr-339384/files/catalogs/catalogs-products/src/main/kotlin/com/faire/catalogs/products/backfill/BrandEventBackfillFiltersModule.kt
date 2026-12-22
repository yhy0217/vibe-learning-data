package com.faire.catalogs.products.backfill

import com.faire.core.event.NamedEventBackfillFilterModule
import com.faire.core.misk.inject.KAbstractModule

internal object BrandEventBackfillFiltersModule : KAbstractModule() {
    override fun configure() {
        NamedEventBackfillFilterModule.bindFilter<BrandNonDeletedProductsEventBackfillFilter>(
            binder(),
            BrandNonDeletedProductsEventBackfillFilter.FILTER_NAME,
        )
        NamedEventBackfillFilterModule.bindFilter<BrandProductOptionsEventBackfillFilter>(
            binder(),
            BrandProductOptionsEventBackfillFilter.FILTER_NAME,
        )
        NamedEventBackfillFilterModule.bindFilter<BrandFulfillmentPreferencesEventBackfillFilter>(
            binder(),
            BrandFulfillmentPreferencesEventBackfillFilter.FILTER_NAME,
        )
    }
}
