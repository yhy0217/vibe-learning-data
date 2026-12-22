package com.faire.product_detail_page.producers

import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the Insider trial NUX banner, or null when it does not render.
 *
 * The promo-messages endpoint is what actually serves this banner to the PDP; the page graph resolves it
 * only so surfaces here can tell whether the banner already carries the Insider free-shipping copy they
 * would otherwise repeat. Resolving the banner itself, rather than re-deriving its conditions, keeps the
 * two in step even when the independently cached Insider coverage paths disagree.
 *
 * The retailer side of the minimum comes from [LayoutBrandMinimumsRetailerFetcher] rather than from
 * [Retailer] directly: `Retailer.orderMinimumOverrides` is always empty in this service, and an empty
 * override list computes a non-zero minimum where an override should short-circuit it to zero. The
 * minimum is not cosmetic here — it decides whether the banner names a free-shipping threshold, so an
 * overstated minimum silently changes the copy rather than failing.
 */
@Singleton
internal class TrialNuxBannerProducer @Inject constructor(
    private val brandMinimums: BrandMinimums,
    private val coreInsiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder,
    private val layoutBrandMinimumsRetailerFetcher: LayoutBrandMinimumsRetailerFetcher,
    private val userSessionCurrencyProvider: CoreUserSessionCurrencyProvider,
) : Producer {
    @Produces
    fun produces(retailer: Retailer?, brand: Brand): InformationMessage? {
        if (retailer == null) return null

        val brandMinimum = brandMinimums.getEffectiveBrandMinimum(
            layoutBrandMinimumsRetailerFetcher.get(retailer, listOf(brand.token!!.toToken<BRAND>())),
            LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand),
            userSessionCurrencyProvider.get(),
        )
        return coreInsiderBrandLabelBuilder.buildProductPageTrialNuxBanner(retailer, brand, brandMinimum)
    }
}
