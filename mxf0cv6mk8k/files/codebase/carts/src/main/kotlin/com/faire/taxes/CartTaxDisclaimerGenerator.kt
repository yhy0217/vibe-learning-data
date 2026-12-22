package com.faire.taxes

import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.Disclaimer
import com.faire.taxes.TaxExemptReason.AUS_GST_EXPORT
import com.faire.taxes.TaxExemptReason.BRAND_NOT_GST_REGISTERED
import com.faire.taxes.TaxExemptReason.BRAND_NOT_VAT_REGISTERED
import com.faire.taxes.TaxExemptReason.IMPORT
import com.faire.taxes.TaxExemptReason.NONE
import com.faire.taxes.TaxExemptReason.VAT_AND_RECARGO_REVERSE_CHARGE
import com.faire.taxes.TaxExemptReason.VAT_EXPORT
import com.faire.taxes.TaxExemptReason.VAT_EXPORT_FROM_EUROPEAN_UNION
import com.faire.taxes.TaxExemptReason.VAT_INTRA_COMMUNITY_SUPPLY
import com.faire.taxes.TaxExemptReason.VAT_REVERSE_CHARGE
import com.faire.taxes.TaxExemptReason.VAT_SHIPS_OUTSIDE_EUROPE
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

@Singleton
internal class CartTaxDisclaimerGenerator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val taxExemptionUtils: TaxExemptionUtils,
    private val taxServices: MutableSet<TaxService>,
) {
    // TODO(ryan.orr): unify how cart is using disclaimers and tax amounts so it can just use TaxSummary
    fun getDisclaimer(
        retailerTaxInformation: RetailerTaxInformation,
        brandTaxInformation: BrandTaxInformation,
        applyTaxesAsOf: DateTime,
    ): Disclaimer? {
        // There is no specific tax exemption disclaimer logic for consumable orders in cart, hard-code to false
        val taxContext = TaxContext(
            applyTaxesAsOf = applyTaxesAsOf,
            isConsumableOrder = false,
            brandToRetailerExchangeRate = MoneyChanger.identityRate(CurrencyUnit.USD), // Not required
        )
        val eligibleTaxTypes = taxServices.flatMap {
            it.getEligibleTaxTypes(brandTaxInformation, retailerTaxInformation, taxContext)
        }
        val taxExemptReason = taxExemptionUtils.getRetailerTaxExemptReason(
            eligibleTaxTypes = eligibleTaxTypes,
            retailerTaxInformation = retailerTaxInformation,
            brandTaxInformation = brandTaxInformation,
        )
        val taxDisclaimerMessage = when (taxExemptReason) {
            VAT_INTRA_COMMUNITY_SUPPLY -> stringTranslator.get("checkout.vat.intra_community")
            VAT_REVERSE_CHARGE -> stringTranslator.get("checkout.vat.reverse_charge")
            VAT_AND_RECARGO_REVERSE_CHARGE -> stringTranslator.get("checkout.vat_and_recargo.reverse_charge")
            AUS_GST_EXPORT,
            BRAND_NOT_GST_REGISTERED,
            BRAND_NOT_VAT_REGISTERED,
            VAT_EXPORT_FROM_EUROPEAN_UNION,
            VAT_SHIPS_OUTSIDE_EUROPE,
            VAT_EXPORT,
            IMPORT,
            NONE,
            -> null
        }
        return taxDisclaimerMessage?.let { Disclaimer(message = it) }
    }
}
