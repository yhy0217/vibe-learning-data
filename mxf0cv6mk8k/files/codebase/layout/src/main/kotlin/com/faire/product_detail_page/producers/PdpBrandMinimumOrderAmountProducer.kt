package com.faire.product_detail_page.producers

import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.PdpBrandMinimumOrderAmount
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PdpBrandMinimumOrderAmountProducer @Inject constructor(
    private val brandMinimums: BrandMinimums,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val layoutBrandMinimumsRetailerFetcher: LayoutBrandMinimumsRetailerFetcher,
    private val userSessionCurrencyProvider: CoreUserSessionCurrencyProvider,
) : Producer {
    @Produces
    @PdpBrandMinimumOrderAmount
    fun produces(brand: Brand, retailer: Retailer?): FaireMoney? {
        if (faireFulfillmentEligibilityChecker.isFaireSourceBrandForRetailer(brand, retailer)) return null

        val brandToken = brand.token!!.toToken<BRAND>()
        return brandMinimums.getEffectiveBrandMinimum(
            retailer?.let { layoutBrandMinimumsRetailerFetcher.get(it, listOf(brandToken)) },
            LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand),
            userSessionCurrencyProvider.get(),
        )
    }
}
