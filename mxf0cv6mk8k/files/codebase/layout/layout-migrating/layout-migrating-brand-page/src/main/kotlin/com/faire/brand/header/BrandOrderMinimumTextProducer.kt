package com.faire.brand.header

import com.faire.brand.header.producer_qualifiers.DisplayedBrandMinimum
import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.brand.shared.producer_qualifiers.HasPreviousOrders
import com.faire.core.session.CurrentUser
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class BrandOrderMinimumTextProducer @Inject internal constructor(
    private val moneyFormatter: MoneyFormatter,
    private val stringTranslator: StringTranslator,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
) : Producer {
    @Produces
    fun produce(
        @DisplayedBrandMinimum displayedBrandMinimum: FaireMoney?,
        @HasPreviousOrders hasPreviousOrders: Boolean,
        brand: Brand,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
        sessionData: SessionData,
        @CurrentUser currencyUnit: CurrencyUnit?,
    ): String? {
        val isFaireSourceBrandForRetailer =
            isFaireSourceEligibleRetailer && faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand)
        val sharedMinimum = if (isFaireSourceBrandForRetailer && currencyUnit != null) {
            faireSourceMinimumOrderAmountResolver.getSharedMinimumToDisplayAndRecordAssignment(
                retailerSessionData = RetailerSessionData.fromSessionData(sessionData),
                currencyUnit = currencyUnit,
            )
        } else {
            null
        }
        if (sharedMinimum != null) {
            return stringTranslator.get(
                "brand_view.header.shared_minimum",
                moneyFormatter.format(sharedMinimum, showCents = NONZERO),
            )
        }
        if (displayedBrandMinimum == null) return null

        val formattedMinimum = moneyFormatter.format(displayedBrandMinimum, showCents = NONZERO)
        return if (hasPreviousOrders) {
            stringTranslator.get(
                "brand_view.header.reorder_minimum",
                mapOf("amount" to formattedMinimum),
            )
        } else {
            stringTranslator.get("brand_view.header.order_minimum", formattedMinimum)
        }
    }
}
