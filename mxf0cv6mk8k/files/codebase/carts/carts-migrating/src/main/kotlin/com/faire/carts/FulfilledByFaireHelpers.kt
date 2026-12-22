package com.faire.carts

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceDoubleDashWindowCalculator
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.money.MoneyChanger
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
class FulfilledByFaireHelpers @Inject internal constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val moneyChanger: MoneyChanger,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val faireSourceDoubleDashWindowCalculator: FaireSourceDoubleDashWindowCalculator,
) {

    fun isFbfBenefitBrandsReadyForCheckout(
        retailer: Retailer,
        retailerCurrency: CurrencyUnit,
        brandCarts: List<BrandCart>,
    ): Boolean {
        if (!isFaireSourceEligibleRetailer(retailer)) return false

        val fbfBrandItems = brandCarts
            .filter { it.fulfilledByFaireBenefitsType == FULFILLED_BY_FAIRE_LAUNCH_BENEFITS }
            .flatMap { it.items }
        if (fbfBrandItems.isEmpty()) return false

        val fbfCrossBrandMinimum = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(retailerCurrency)
        var fbfBrandCartTotal = moneyOf(0L, retailerCurrency)
        for (item in fbfBrandItems) {
            val itemPrice = item.totalPrice ?: moneyOf(0L, retailerCurrency)
            fbfBrandCartTotal += moneyChanger.convert(itemPrice, retailerCurrency)

            // Early exit if cross brand minimum has been crossed to minimize latency
            if (fbfBrandCartTotal >= fbfCrossBrandMinimum) return true
        }
        return faireSourceDoubleDashWindowCalculator.isCurrentRetailerInDoubleDashWindow()
    }

    fun isFaireSourceEligibleRetailer(retailer: Retailer): Boolean {
        return faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailer)
    }
}
