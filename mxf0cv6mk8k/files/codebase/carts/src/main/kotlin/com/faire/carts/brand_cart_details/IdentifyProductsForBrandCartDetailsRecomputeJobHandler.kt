package com.faire.carts.brand_cart_details

import com.faire.carts.persistence.DbCartItemTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class IdentifyProductsForBrandCartDetailsRecomputeJobHandler @Inject constructor() :
    IdentifyEntitiesForBrandCartDetailsRecomputeJobHandler<PRODUCT>() {

    override val origin = BrandCartDetailsRecomputeOrigin.PRODUCT_LEVEL_CHANGE

    override fun getPaginatedBrandCartTokens(
        entityTokens: Set<Token<PRODUCT>>,
        startToken: Token<BRAND_CART>?,
        maxResults: Int,
    ): Set<Token<BRAND_CART>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addIn(cartItems.productToken, entityTokens)
                addIsNull(cartItems.checkedOutAt)
                addEq(cartItems.hasPositiveQuantity, true)

                orderAsc(cartItems.brandCartToken)

                if (startToken != null) addGe(cartItems.brandCartToken, startToken)

                project(cartItems.brandCartToken)
            }.distinct().maxResults(maxResults).set()
        }
    }

    override fun createNextJob(
        entityTokens: Set<Token<PRODUCT>>,
        cursor: Token<BRAND_CART>?,
    ): IdentifyEntitiesForBrandCartDetailsRecomputeJob<PRODUCT> = IdentifyProductsForBrandCartDetailsRecomputeJob(entityTokens, cursor)
}
