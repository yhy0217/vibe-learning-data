package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.InsiderCheckoutMessage
import com.faire.carts.toDomain
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.checkout_summary.CheckoutInsiderFreeShippingDedup
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.CalculatedOrder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.ProtoInsiderCheckoutData
import com.faire.proto.data.Retailer
import com.faire.shipments.FreeShippingService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INSIDER)
@Singleton
class CheckoutSummaryRpcInsiderCheckoutInformationMessageProducer @Inject internal constructor(
    private val freeShippingService: FreeShippingService,
) : Producer {
    @Produces
    fun produce(
        insiderCheckoutData: ProtoInsiderCheckoutData,
        retailer: Retailer,
        brands: Map<Token<BRAND>, Brand>,
        brandStats: Map<Token<BRAND>, BrandStats>,
        calculatedOrder: CalculatedOrder,
    ): InsiderCheckoutMessage? {
        return CheckoutInsiderFreeShippingDedup.dropIfSuppressed(
            candidate = insiderCheckoutData.insiderCheckoutMessage?.toDomain(),
            retailer = retailer,
            brands = brands,
            itemTotalByBrand = brandStats.mapValues { it.value.itemTotal },
            calculatedOrder = calculatedOrder,
            freeShippingService = freeShippingService,
        )
    }
}
