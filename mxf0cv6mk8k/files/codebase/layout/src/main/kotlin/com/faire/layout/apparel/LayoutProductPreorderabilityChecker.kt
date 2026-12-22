package com.faire.layout.apparel

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.DbProductProjectedQueryScope
import com.faire.layout.persistence.DbProductTable
import com.faire.layout.persistence.DbProductTableDefType
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductPreorderabilityChecker
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductPreorderabilityChecker @Inject constructor(
    private val transactor: Transactor,
) : ProductPreorderabilityChecker {
    override fun getProductPreorderability(tokens: List<Token<PRODUCT>>): Map<Token<PRODUCT>, Boolean> {
        val defaultPreorderabilityMap = tokens.associateWith { false }
        val actualPreorderabilityMap = tokens.chunked(100).flatMap { tokenChunk ->
            transactor.callReplicaReadOnly { session ->
                session.createYawnProjectedCriteria(DbProductTable) { products ->
                    addIn(products.token, tokenChunk)
                    addProductIsPublishedAndForSale(products)

                    project(YawnProjections.pair(products.token, products.preorderable))
                }.list()
            }
        }.toMap()

        // For products we filtered out in the query, we should set the value to false.
        // The RHS (our real data) overrides the LHS (our default).
        return defaultPreorderabilityMap + actualPreorderabilityMap
    }
}

private fun DbProductProjectedQueryScope<*>.addProductIsPublishedAndForSale(
    products: DbProductTableDefType,
) {
    addEq(products.lifecycleState, LifecycleState.PUBLISHED)
    addEq(products.state, Product.State.FOR_SALE)
}
