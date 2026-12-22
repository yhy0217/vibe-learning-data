package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.CalculatedOrder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
class CheckoutSummaryZeroOrderMessageProducer @Inject internal constructor(
    private val zeroOrderCopyResolver: CheckoutSummaryZeroOrderCopyResolver,
) : Producer {

    @Produces
    fun produce(
        calculatedOrder: CalculatedOrder,
        estimatedDutiesAndTaxesByBrand: Map<Token<BRAND>, List<TaxDetail>?>,
    ): InformationMessage? {
        val copy = zeroOrderCopyResolver.resolve(calculatedOrder, estimatedDutiesAndTaxesByBrand) ?: return null
        return InformationMessage(
            text = copy.text,
            title = copy.title,
            backgroundColor = "E2E7F0",
            textColor = "333333",
            type = if (copy.title != null) {
                InformationMessage.Type.ZERO_DOLLAR_ORDER
            } else {
                InformationMessage.Type.ZERO_DOLLAR_ORDER_WITH_ADDITIONAL_COST
            },
        )
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class CheckoutSummaryZeroOrderMessage
