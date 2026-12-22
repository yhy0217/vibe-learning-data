package com.faire.catalogs.brand.events

import com.faire.brands.BrandEvent
import com.faire.catalogs.brand.api.BrandsCache
import com.faire.catalogs.brand.persistence.cache.CatalogsBrandCatalogLocaleKeyProviderDataLoader
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_CORE)
internal class CatalogsBrandCacheReplicationEventConsumer @Inject constructor(
    private val brandsCache: BrandsCache,
    private val brandCatalogLocaleKeyProviderDataLoader: CatalogsBrandCatalogLocaleKeyProviderDataLoader,
) : BatchEventConsumer<BrandEvent> {

    override fun consumeBatch(events: List<BrandEvent>) {
        val brandTokens = events.map { it.token }
        brandsCache.invalidateBrands(brandTokens)
        brandCatalogLocaleKeyProviderDataLoader.invalidateDefaultCatalogBuildLocaleKeys(brandTokens)
    }
}
