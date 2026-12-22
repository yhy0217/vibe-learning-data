package com.faire.retailers.restrictions

import com.faire.address.Country
import com.faire.common.SupportArticle.IMPORTING_CONTROLLED_GOODS
import com.faire.common.UrlFactory
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.money.sumByFaireMoney
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.Disclaimer.Icon.CAUTION
import com.faire.restricted_products.RetailerRestrictionFetcher
import com.faire.restricted_products.TaxonomyRestrictionValueV3
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(CART)

@Singleton
internal class CartRetailerRestrictionsDisclaimerGenerator @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val moneyFormatter: MoneyFormatter,
    private val retailerRestrictionFetcher: RetailerRestrictionFetcher,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun getDisclaimer(
        destinationCountry: Country,
        currency: CurrencyUnit,
        taxonomyRestrictions: List<TaxonomyRestrictionValueV3>,
    ): Disclaimer? {
        val disclaimerTaxonomyRestrictions = taxonomyRestrictions.filter { !it.isBlocked }
        if (disclaimerTaxonomyRestrictions.isEmpty()) {
            return null
        }

        logger.info("Found ${disclaimerTaxonomyRestrictions.size} restrictions for cartItems")

        val feeAmount = disclaimerTaxonomyRestrictions.sumByFaireMoney { it.feeAmount }
        val retailerFeeAmount = moneyChanger.convert(feeAmount, currency)
        val formattedFeeAmount = moneyFormatter.format(
            money = retailerFeeAmount,
            showCents = NONZERO,
        )
        val restrictedTypes = disclaimerTaxonomyRestrictions.map {
            retailerRestrictionFetcher.getRestrictedProductTypeText(it.restrictedProductType)
        }
        val countryString = stringTranslator.getCountryName(destinationCountry)

        return Disclaimer(
            message = stringTranslator.get(
                "disclaimer.taxonomy_restriction.message.warning",
                formattedFeeAmount,
                restrictedTypes.joinToString(),
                countryString,
            ),
            helpLink = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
                .supportArticle(IMPORTING_CONTROLLED_GOODS).toString(),
            icon = CAUTION,
            iconColor = "#333333",
        )
    }
}
