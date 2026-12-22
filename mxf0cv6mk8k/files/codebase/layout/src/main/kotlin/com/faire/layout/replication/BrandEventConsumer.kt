package com.faire.layout.replication

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.brand.catalog.CoreBrandCatalogCurrencyProvider
import com.faire.brands.BrandEvent
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brands.loyalty.top_brand.LayoutTopShopCachedActiveEnrollmentLookup
import com.faire.layout.persistence.DbBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class BrandEventConsumer @Inject constructor(
    private val layoutTopShopCachedActiveEnrollmentLookup: LayoutTopShopCachedActiveEnrollmentLookup,
    private val activeApparelBrandTokensCache: ActiveApparelBrandTokensCache,
    private val coreBrandCatalogCurrencyProvider: CoreBrandCatalogCurrencyProvider,
) : BatchReplicatedExposedEntityEventConsumer<DbBrand, BrandEvent, BRAND>() {
    override fun afterCommit(events: List<BrandEvent>) {
        val brandTokens = events.map { it.token }
        layoutTopShopCachedActiveEnrollmentLookup.invalidateCache(brandTokens)
        activeApparelBrandTokensCache.invalidateCache(brandTokens)
        coreBrandCatalogCurrencyProvider.invalidateCache(brandTokens)
    }
}
