package com.faire.layout.retailer_assistant

import com.faire.brand.BrandMinimums
import com.faire.brand.fromLayoutBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.money.MoneyChanger
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class RetailerAssistantBrandMinimumsLoader @Inject constructor(
    private val brandMinimums: BrandMinimums,
    private val layoutBrandMinimumsRetailerFetcher: LayoutBrandMinimumsRetailerFetcher,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val moneyChanger: MoneyChanger,
) {
    fun load(
        brands: Collection<LayoutBrand>,
        retailer: Retailer,
        currency: CurrencyUnit,
    ): Map<Token<BRAND>, BrandMinimumAmounts> {
        val minimumsBrands = brands.map { BrandMinimums.BrandMinimumsBrand.fromLayoutBrand(it) }
        val minimumsRetailer = layoutBrandMinimumsRetailerFetcher.get(retailer, minimumsBrands.map { it.token })
        val faireSourceBrandTokens = faireFulfillmentEligibilityChecker.findFaireSourceBrandTokens(
            fulfilledByFaireStatusByBrandToken = brands.associate { brand ->
                brand.token!!.toToken<BRAND>() to brand.fulfilledByFaireStatus
            },
            retailer = retailer,
        )
        val effectiveMinimumsByBrandToken = brandMinimums.getEffectiveBrandMinimumsForDisplay(
            effectiveBrandMinimumsByBrandToken = brandMinimums.getEffectiveBrandMinimums(
                minimumsRetailer,
                minimumsBrands,
                currency,
            ),
            brandTokensWithVisibleFaireSourceLabel = faireSourceBrandTokens,
        )
        val faireSourceMinimum = faireSourceBrandTokens
            .takeIf { it.isNotEmpty() }
            ?.let { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(currency) }

        return minimumsBrands.associate { minimumsBrand ->
            val countryMinimum = brandMinimums.getRetailerCountryMinimumsUsaDefault(minimumsRetailer, minimumsBrand)
            minimumsBrand.token to BrandMinimumAmounts(
                firstOrderMinimumAmount = countryMinimum.firstOrderMinimum?.let { moneyChanger.convert(it, currency) },
                reorderMinimumAmount = countryMinimum.reorderMinimum?.let { moneyChanger.convert(it, currency) },
                effectiveMinimumOrderAmount = effectiveMinimumsByBrandToken[minimumsBrand.token],
                faireSourceMinimumOrderAmount = faireSourceMinimum?.takeIf { minimumsBrand.token in faireSourceBrandTokens },
            )
        }
    }

    data class BrandMinimumAmounts(
        val firstOrderMinimumAmount: FaireMoney?,
        val reorderMinimumAmount: FaireMoney?,
        val effectiveMinimumOrderAmount: FaireMoney?,
        val faireSourceMinimumOrderAmount: FaireMoney?,
    )
}
