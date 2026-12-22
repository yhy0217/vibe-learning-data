package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory.VariantSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.orders.CalculatedOrder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.MessagingBannerComponent
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
class CheckoutSummaryZeroOrderBannerProducer @Inject internal constructor(
    private val zeroOrderCopyResolver: CheckoutSummaryZeroOrderCopyResolver,
) : Producer {

    @Produces
    fun produce(
        calculatedOrder: CalculatedOrder,
        estimatedDutiesAndTaxesByBrand: Map<Token<BRAND>, List<TaxDetail>?>,
    ): MessagingBannerComponent? {
        val copy = zeroOrderCopyResolver.resolve(calculatedOrder, estimatedDutiesAndTaxesByBrand) ?: return null
        return SDUIMessagingBannerFactory.buildBanner(
            variant = VariantSpec.VariantInfo(),
            label = copy.title,
            description = SDUITextFactory.createSDUIText(content = copy.text),
        )
    }
}
