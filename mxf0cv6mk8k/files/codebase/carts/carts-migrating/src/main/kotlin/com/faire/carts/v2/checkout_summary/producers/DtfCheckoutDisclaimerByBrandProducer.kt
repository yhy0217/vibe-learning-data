package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.carts.dtf_disclaimers.CartDtfDisclaimerGenerator
import com.faire.carts.v2.checkout_summary.qualifiers.DdpWhitelistedByBrandToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandOrder.FreeDutiesReason
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import com.faire.taxes.CoreTaxInformationGenerator
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.DUTIES)
@Singleton
class DtfCheckoutDisclaimerByBrandProducer @Inject internal constructor(
    private val cartDtfDisclaimerGenerator: CartDtfDisclaimerGenerator,
) : Producer {
    @Produces
    fun produce(
        retailer: Retailer,
        brands: Map<Token<BRAND>, Brand>,
        brandCarts: List<BrandCart>,
        destinationCountry: Country?,
        @CurrentUser displayCurrency: CurrencyUnit,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        freeDutiesReasonByBrand: Map<Token<BRAND>, FreeDutiesReason?>,
        @DdpWhitelistedByBrandToken ddpWhitelistedByBrandToken: Map<Token<BRAND>, Boolean>,
    ): Map<Token<BRAND>, Disclaimer> {
        val retailerToken = retailer.token?.toToken<RETAILER>() ?: return mapOf()
        if (destinationCountry == null) return mapOf()
        val isMultiBrandCheckout = brandCarts.count { it.items.isNotEmpty() } > 1

        return brandCarts.mapNotNull { brandCart ->
            val brandToken = brandCart.brandToken?.toToken<BRAND>() ?: return@mapNotNull null
            val brand = brands[brandToken] ?: return@mapNotNull null
            val brandTaxInformation = CoreTaxInformationGenerator.getBrandTaxInformation(brand, brandTaxFormInfo = null)
            val disclaimer = cartDtfDisclaimerGenerator.getCheckoutDisclaimer(
                retailerToken = retailerToken,
                freeDutiesReason = freeDutiesReasonByBrand[brandToken],
                sourceCountry = brandTaxInformation.taxableCountry,
                retailerCountry = destinationCountry,
                estimatedDutiesAndTaxes = estimatedDutiesAndTaxesForBrand[brandToken].orEmpty(),
                currency = displayCurrency,
                ddpWhitelisted = ddpWhitelistedByBrandToken[brandToken],
                isMultiBrandCheckout = isMultiBrandCheckout,
            )
            disclaimer?.let { brandToken to it }
        }.toMap()
    }
}
