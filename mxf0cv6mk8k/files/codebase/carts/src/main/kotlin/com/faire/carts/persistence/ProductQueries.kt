package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.protos.ProductAvailabilityStatusCalculator
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjection
import org.hibernate.sql.JoinType

internal object ProductQueries : EntityWithTokenQueries<DbProduct, PRODUCT>(DbProduct::class.java) {
    fun getProductTokenAndMadeInCountry(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<ProductTokenAndMadeInCountry> {
        return session.createYawnProjectedCriteria(DbProductTable) { products ->
            addIn(products.token, productTokens)
            project(
                ProductQueries_ProductTokenAndMadeInCountryProjection.create(
                    productToken = products.token,
                    madeInCountry = products.madeInCountry,
                ),
            )
        }.list()
    }

    fun getProductsDataForCartItemIssuesValidation(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<ProductDataForCartItemIssuesValidation> {
        return session.createYawnProjectedCriteria(DbProductTable) { product ->
            val taxonomyType = join(product.taxonomyType, JoinType.LEFT_OUTER_JOIN)

            addIn(product.token, productTokens)

            project(
                ProductQueries_ProductDataForCartItemIssuesValidationProjection.create(
                    token = product.token,
                    name = product.name,
                    lifecycleState = product.lifecycleState,
                    state = product.state,
                    allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock,
                    unitMultiplier = product.unitMultiplier,
                    taxonomyTypeToken = product.taxonomyTypeToken,
                    taxonomyTypeName = taxonomyType.name,
                    minOrderQuantity = product.minOrderQuantity,
                    perStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
                    merchandisingType = product.merchandisingType,
                ),
            )
        }.list()
    }

    @YawnProjection
    internal data class ProductTokenAndMadeInCountry(
        val productToken: Token<PRODUCT>,
        val madeInCountry: Country?,
    )

    @YawnProjection
    internal data class ProductDataForCartItemIssuesValidation(
        val token: Token<PRODUCT>,
        val name: String,
        val lifecycleState: Product.LifecycleState,
        val state: Product.State,
        val allowSalesWhenOutOfStock: Boolean,
        val unitMultiplier: Long,
        val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        val taxonomyTypeName: String?,
        val minOrderQuantity: Long,
        val perStyleMinOrderQuantity: Long,
        val merchandisingType: Product.MerchandisingType?,
    ) {
        fun isForSale(): Boolean = ProductAvailabilityStatusCalculator.isForSale(lifecycleState, state)

        fun isSalesPaused(): Boolean = lifecycleState == Product.LifecycleState.PUBLISHED && state == Product.State.SALES_PAUSED

        fun isOpenSizing(): Boolean = perStyleMinOrderQuantity > 0
    }
}
