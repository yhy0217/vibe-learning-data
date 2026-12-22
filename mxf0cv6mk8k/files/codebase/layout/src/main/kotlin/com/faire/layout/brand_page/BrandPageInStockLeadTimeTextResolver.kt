package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.producers.InStockLeadTimeTextProvider
import com.faire.layout.LayoutEntitiesProvider
import com.faire.localization.StringTranslator
import com.faire.product.ProductLeadTimeBoundsResolver
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.settings.EnableBrandPageShipDateFilterSetting.ENABLE_BRAND_PAGE_SHIP_DATE_FILTER_261028
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RANGE_KEY = "layout.brand_page.product_tile.in_stock_lead_time.range"
private const val SHIPS_ASAP_KEY = "brand_page.filter.preorder.ships_asap"
private const val TODAY_KEY = "layout.brand_page.product_tile.in_stock_lead_time.today"
private const val WITHIN_KEY = "layout.brand_page.product_tile.in_stock_lead_time.within"

@Singleton
internal class BrandPageInStockLeadTimeTextResolver @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val productLeadTimeOverridesLoader: ProductLeadTimeOverridesLoader,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
) {
    fun resolve(filterKeys: List<String>, brandToken: Token<BRAND>): InStockLeadTimeTextProvider? {
        if (filterKeys.none { it.startsWith(SearchFilterKeys.SHIP_DATE_PREFIX) }) return null
        if (!isShipDateFilterEnabled()) return null

        return BrandInStockLeadTimeTextProvider(brandToken)
    }

    private inner class BrandInStockLeadTimeTextProvider(
        private val brandToken: Token<BRAND>,
    ) : InStockLeadTimeTextProvider {
        override fun textByProductToken(
            brandTokenByProductToken: Map<Token<PRODUCT>, Token<BRAND>>,
        ): Map<Token<PRODUCT>, String> {
            val productTokens = brandTokenByProductToken.filterValues { it == brandToken }.keys
            if (productTokens.isEmpty()) return mapOf()

            val brand = layoutEntitiesProvider.getLayoutBrand(brandToken)
            val overrides = productLeadTimeOverridesLoader.loadOverrides(productTokens)
            return productTokens.associateWith { productToken ->
                val effectiveBounds = ProductLeadTimeBoundsResolver.resolveEffectiveBoundsForItems(
                    brandLowerBoundLeadTimeDays = brand.lowerBoundLeadTimeDays,
                    brandUpperBoundLeadTimeDays = brand.upperBoundLeadTimeDays,
                    productOverrides = listOfNotNull(overrides[productToken]),
                )
                formatLeadTime(
                    lowerBoundLeadTimeDays = effectiveBounds.lowerBoundLeadTimeDays,
                    upperBoundLeadTimeDays = effectiveBounds.upperBoundLeadTimeDays,
                )
            }
        }
    }

    private fun isShipDateFilterEnabled(): Boolean {
        return RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?.let { settings.get(it, ENABLE_BRAND_PAGE_SHIP_DATE_FILTER_261028) }
            ?: false
    }

    private fun formatLeadTime(lowerBoundLeadTimeDays: Long?, upperBoundLeadTimeDays: Long?): String {
        return when {
            lowerBoundLeadTimeDays == null || upperBoundLeadTimeDays == null -> stringTranslator.get(SHIPS_ASAP_KEY)
            lowerBoundLeadTimeDays == 0L && upperBoundLeadTimeDays == 0L -> stringTranslator.get(TODAY_KEY)
            lowerBoundLeadTimeDays == upperBoundLeadTimeDays || lowerBoundLeadTimeDays == 0L ->
                stringTranslator.get(WITHIN_KEY, mapOf("days" to upperBoundLeadTimeDays))
            else -> stringTranslator.get(
                RANGE_KEY,
                mapOf("lowerBound" to lowerBoundLeadTimeDays, "upperBound" to upperBoundLeadTimeDays),
            )
        }
    }
}
