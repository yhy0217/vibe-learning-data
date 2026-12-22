package com.faire.carts.v2.cart_summary

import com.faire.carts.FulfilledByFaireHelpers
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class CartSummaryFbfBenefitsCheckProducer @Inject internal constructor(
    private val fulfilledByFaireHelpers: FulfilledByFaireHelpers,
) : Producer {
    @Produces
    fun produce(
        retailer: Retailer,
        @CurrentUser retailerCurrency: CurrencyUnit,
        brandCarts: List<BrandCart>,
    ): Boolean {
        return fulfilledByFaireHelpers.isFbfBenefitBrandsReadyForCheckout(
            retailer = retailer,
            retailerCurrency = retailerCurrency,
            brandCarts = brandCarts,
        )
    }
}
