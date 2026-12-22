package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.layout.persistence.CartItemQueries
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory
import com.faire.pdp.producers.suggested_orders.RetailerCartQuantities
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerCartQuantitiesProducer @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        productToken: Token<PRODUCT>,
        retailer: Retailer?,
        productOrderHistory: ProductOrderHistory?,
        variantUpsellRanking: Result<VariantUpsellRanking?>,
    ): RetailerCartQuantities? {
        if (!RetailerCartQuantities.shouldLoad(settings, sessionData, productOrderHistory, variantUpsellRanking)) {
            return null
        }
        val cartToken = retailer?.activeCartToken?.toToken<CART>() ?: return null

        return RetailerCartQuantities(
            quantityByProductOptionToken = transactor.callReplicaReadOnly { session ->
                CartItemQueries.quantityByProductOptionToken(
                    session = session,
                    cartToken = cartToken,
                    productToken = productToken,
                )
            },
        )
    }
}
