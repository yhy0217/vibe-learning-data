package com.faire.carts.brand_cart_details

import com.faire.carts.persistence.DbBrandCartTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class IdentifyBrandsForBrandCartDetailsRecomputeJobHandler @Inject constructor() :
    IdentifyEntitiesForBrandCartDetailsRecomputeJobHandler<BRAND>() {

    override val origin = BrandCartDetailsRecomputeOrigin.BRAND_LEVEL_CHANGE

    override fun getPaginatedBrandCartTokens(
        entityTokens: Set<Token<BRAND>>,
        startToken: Token<BRAND_CART>?,
        maxResults: Int,
    ): Set<Token<BRAND_CART>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addIn(brandCarts.brandToken, entityTokens)
                addIsNull(brandCarts.checkedOutAt)
                addEq(brandCarts.hasPositiveQuantityItem, true)

                orderAsc(brandCarts.token)

                if (startToken != null) addGe(brandCarts.token, startToken)

                project(brandCarts.token)
            }.maxResults(maxResults).set()
        }
    }

    override fun createNextJob(
        entityTokens: Set<Token<BRAND>>,
        cursor: Token<BRAND_CART>?,
    ): IdentifyEntitiesForBrandCartDetailsRecomputeJob<BRAND> = IdentifyBrandsForBrandCartDetailsRecomputeJob(entityTokens, cursor)
}
