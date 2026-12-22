@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.brand.promos.CondensedClientNavigationActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageBrandSpecificCreditBalanceFetcher
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isZero
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.orders.brand_orders.CoreBrandOrderSetting.FAIRE_CREDIT_DETAILS_ENABLED_SYNC_251030
import com.faire.orders.brand_orders.CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandSpecificCredit
import com.faire.proto.data.PromoDisplayText
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewBannerBrandSpecificFaireCreditsPromoProducer @Inject internal constructor(
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val brandSpecificCreditBalanceFetcher: BrandPageBrandSpecificCreditBalanceFetcher,
    private val moneyFormatter: MoneyFormatter,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        sessionData: SessionData,
    ): PromoDisplayInfo? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null

        val volumePricingDisabledSync = settings.get(retailerSessionData, VOLUME_PRICING_DISABLED_251021)
        val faireCreditDetailsEnabledSync = settings.get(retailerSessionData, FAIRE_CREDIT_DETAILS_ENABLED_SYNC_251030)
        if (!(volumePricingDisabledSync && faireCreditDetailsEnabledSync)) {
            return null
        }

        val retailerToken = retailerSessionData.retailerToken
        val brandToken = brand.token!!.toToken<BRAND>()
        // Should all be the same currency
        val remainingCreditBalancesForBrand = brandSpecificCreditBalanceFetcher.getNonExpiredCreditBalances(
            retailerToken = retailerToken,
            brandToken = brandToken,
            type = null, // all types
        )

        if (remainingCreditBalancesForBrand.isEmpty()) {
            return null
        }
        // Null case should never happen, but would rather not bring down the page in that case.
        // This mirrors how the brand specific credit queries pull a currency (they take the first).
        val remainingCreditBalanceCurrency = remainingCreditBalancesForBrand.firstOrNull()?.remainingCreditBalance?.currency ?: return null
        val remainingCreditBalanceForBrand = remainingCreditBalancesForBrand
            .sumByFaireMoney(remainingCreditBalanceCurrency) {
                it.remainingCreditBalance ?: moneyOf(0, remainingCreditBalanceCurrency)
            }

        if (remainingCreditBalanceForBrand.isZero()) {
            return null
        }

        val formattedRemainingBalance = moneyFormatter.format(remainingCreditBalanceForBrand, showCurrencySymbol = true)
        val cardTitle = stringTranslator.get("brand_view.faire_credits.promo_card.title", formattedRemainingBalance)
        val cardCtaText = stringTranslator.get("brand_view.promo.cta.see_details")

        val modalCreditDetails = remainingCreditBalancesForBrand
            .asSequence()
            .filter { (it.remainingCreditBalance?.amountCents ?: 0) > 0 }
            .sortedByDescending { it.remainingCreditExpirationDate }
            .map { creditBalance ->

                val formattedAmount = moneyFormatter.format(
                    creditBalance.remainingCreditBalance!!,
                    showCurrencySymbol = true,
                )
                val formattedExpiresAtDate = dateFormatter.format(
                    creditBalance.remainingCreditExpirationDate!!.toDateTime(),
                    FaireDateFormat.SHORT_DATE_WITH_YEAR,
                )
                val creditType = creditBalance.creditType!!

                PromoDisplayText.DeferredToClientAction.FaireCreditMetadata.CreditDetails(
                    creditDescription = stringTranslator.get(
                        "brand_view.faire_credits.modal.credit_details.line_item.expiry_date",
                        formattedExpiresAtDate,
                    ),
                    creditTitle = when (creditType) {
                        BrandSpecificCredit.BrandSpecificCreditType.EXCLUSIVITY ->
                            stringTranslator.get(
                                "brand_view.faire_credits.modal.credit_details.line_item.exclusivity_balance",
                                formattedAmount,
                            )
                        BrandSpecificCredit.BrandSpecificCreditType.VOLUME_PRICING ->
                            stringTranslator.get(
                                "brand_view.faire_credits.modal.credit_details.line_item.volume_pricing_balance",
                                formattedAmount,
                            )
                        BrandSpecificCredit.BrandSpecificCreditType.BRAND_SPECIFIC_CREDIT_TYPE_UNKNOWN ->
                            // Shouldn't hit this case, but allows an exhaustive enum without needing a throw
                            stringTranslator.get(
                                "brand_view.faire_credits.modal.credit_details.line_item.generic_balance",
                                formattedAmount,
                            )
                    },
                )
            }
            .toList()

        return CondensedClientNavigationActionDisplayInfo.faireCredit(
            title = cardTitle,
            ctaText = cardCtaText,
            faireCreditMetadata = PromoDisplayText.DeferredToClientAction.FaireCreditMetadata(
                title = stringTranslator.get("brand_view.faire_credits.modal.credit_details.title", brand.name ?: brandToken),
                description = stringTranslator.get("brand_view.faire_credits.modal.credit_details.description"),
                creditDetails = modalCreditDetails,
            ),
        )
    }
}
