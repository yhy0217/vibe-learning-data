package com.faire.product_detail_page.producers

import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.core.session.BrandPreviewInformationProvider
import com.faire.core.session.SessionData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class GeoPriceSwapResolver @Inject constructor(
    private val brandCatalogCurrencyProvider: BrandCatalogCurrencyProvider,
    private val brandPreviewInformationProvider: BrandPreviewInformationProvider,
) {
    fun shouldSwapPrices(sessionData: SessionData): Boolean {
        val sessionBrandToken = sessionData.brandToken ?: sessionData.editingAsBrandToken ?: return true
        return brandPreviewInformationProvider.shouldUseBrandPreviewPrices() ||
            brandCatalogCurrencyProvider.get(sessionBrandToken) != CurrencyUnit.USD
    }
}
