package com.faire.layout.orders

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.OrdersPageLayoutRequest
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class OrdersPageLayoutFetcher @Inject constructor(
    private val ordersPageLayoutCompiler: OrdersPageLayoutCompiler,
) {
    fun getViewLayout(retailerToken: Token<RETAILER>): ViewLayout {
        return ordersPageLayoutCompiler.getSDUIPage(
            identifier = retailerToken.id,
            request = OrdersPageLayoutRequest(),
        )
    }
}
