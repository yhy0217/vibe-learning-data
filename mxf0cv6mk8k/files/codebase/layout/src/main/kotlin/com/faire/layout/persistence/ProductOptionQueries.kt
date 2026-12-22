package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.hasPreorderShipWindowEndedBy
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.CartItem
import com.faire.proto.data.ProductOption
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

internal object ProductOptionQueries :
    EntityWithTokenQueries<DbProductOption, PRODUCT_OPTION>(DbProductOption::class.java) {
    fun getProductOptionCountByProductToken(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Long> {
        return session.createYawnProjectedCriteria(DbProductOptionTable) { productOptions ->
            addIn(productOptions.productToken, productTokens)
            project(
                ProductOptionQueries_ProductOptionCountProjection.create(
                    productToken = YawnProjections.groupBy(productOptions.productToken),
                    productOptionCount = YawnProjections.countDistinct(productOptions.token),
                ),
            )
        }.list()
            .associateBy({ it.productToken }, { it.productOptionCount })
    }

    fun getOrderabilityByTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<ProductOptionAndOrderabilityData> {
        if (productOptionTokens.isEmpty()) return listOf()

        return session.createYawnProjectedCriteria(DbProductOptionTable) { productOption ->
            addIn(productOption.token, productOptionTokens)
            project(
                ProductOptionQueries_ProductOptionAndOrderabilityDataProjection.create(
                    productOptionToken = productOption.token,
                    orderabilityType = productOption.orderabilityType,
                    expectedShipDate = productOption.expectedShipDate,
                    expectedShipWindowDays = productOption.expectedShipWindowDays,
                ),
            )
        }.list()
    }

    @YawnProjection
    data class ProductOptionCount(
        var productToken: Token<PRODUCT>,
        var productOptionCount: Long,
    )

    @YawnProjection
    data class ProductOptionAndOrderabilityData(
        var productOptionToken: Token<PRODUCT_OPTION>,
        var orderabilityType: ProductOption.OrderabilityType?,
        var expectedShipDate: DateTime?,
        var expectedShipWindowDays: Int?,
    ) {
        fun isPreorder(): Boolean = orderabilityType == ProductOption.OrderabilityType.PREORDER

        fun getExpectedShippingWindow(): ShippingWindow? = ShippingWindow.from(expectedShipDate, expectedShipWindowDays)

        fun toShipmentCartItem(cartItem: CartItemPromoDetail, now: DateTime): CartItem {
            val shippingWindow = getExpectedShippingWindow()
            val windowHasEnded = shippingWindow.hasPreorderShipWindowEndedBy(now)
            val isPreorder = isPreorder() && !windowHasEnded
            val shipmentWindow = if (windowHasEnded) null else shippingWindow
            return CartItem(
                token = cartItem.cartItemToken.id,
                quantity = cartItem.quantity,
                preordered = isPreorder,
                expectedShipDate = shipmentWindow?.start?.millis,
                expectedShipWindowDays = shipmentWindow?.durationDays?.toLong(),
            )
        }
    }
}
