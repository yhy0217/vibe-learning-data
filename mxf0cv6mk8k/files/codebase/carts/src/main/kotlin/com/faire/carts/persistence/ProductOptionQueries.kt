package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.ProductAvailabilityStatusCalculator
import com.faire.core.protos.ShippingWindow
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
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
        return session.createYawnProjectedCriteria(DbProductOptionTable) { productOption ->
            addIn(productOption.token, productOptionTokens)
            project(
                ProductOptionQueries_ProductOptionAndOrderabilityDataProjection.create(
                    productOptionToken = productOption.token,
                    brandToken = productOption.brandToken,
                    soldInPrePacks = productOption.soldInPrePacks,
                    orderabilityType = productOption.orderabilityType,
                    expectedShippingDate = productOption.expectedShipDate,
                    expectedShipWindowDays = productOption.expectedShipWindowDays,
                ),
            )
        }.list()
    }

    fun getProductOptionsDataForCartItemIssuesValidation(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<ProductOptionDataForCartItemIssuesValidation> {
        return session.createYawnProjectedCriteria(DbProductOptionTable) { productOption ->
            addIn(productOption.token, productOptionTokens)

            project(
                ProductOptionQueries_ProductOptionDataForCartItemIssuesValidationProjection.create(
                    token = productOption.token,
                    brandToken = productOption.brandToken,
                    lifecycleState = productOption.lifecycleState,
                    state = productOption.state,
                    orderabilityType = productOption.orderabilityType,
                    hasTesters = productOption.hasTesters,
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
        var brandToken: Token<TokenType.BRAND>,
        var soldInPrePacks: Boolean?,
        var orderabilityType: ProductOption.OrderabilityType?,
        var expectedShippingDate: DateTime?,
        var expectedShipWindowDays: Long?,
    ) {

        fun getExpectedShippingWindow(): ShippingWindow? {
            return ShippingWindow.from(expectedShippingDate, expectedShipWindowDays?.toInt())
        }

        fun isPreorder(): Boolean {
            return orderabilityType == ProductOption.OrderabilityType.PREORDER
        }
    }

    @YawnProjection
    internal data class ProductOptionDataForCartItemIssuesValidation(
        val token: Token<PRODUCT_OPTION>,
        val brandToken: Token<BRAND>,
        val lifecycleState: Product.LifecycleState,
        val state: Product.State,
        val orderabilityType: ProductOption.OrderabilityType?,
        val hasTesters: Boolean?,
    ) {
        fun isForSale(): Boolean = ProductAvailabilityStatusCalculator.isForSale(lifecycleState, state)

        fun isSalesPaused(): Boolean = lifecycleState == Product.LifecycleState.PUBLISHED && state == Product.State.SALES_PAUSED

        fun isPreorder(): Boolean = orderabilityType == ProductOption.OrderabilityType.PREORDER
    }
}
