package com.faire.catalogs.products.translation

import com.faire.catalogs.products.translation.service.CatalogsProductUserTranslationFetcher
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.translation.ProductUserTranslationFetcher

internal object ProductUserTranslationFetcherModule : KAbstractModule() {
    override fun configure() {
        bind<ProductUserTranslationFetcher>().to<CatalogsProductUserTranslationFetcher>()
    }
}
