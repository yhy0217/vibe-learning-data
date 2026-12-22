package com.faire.unlisted_products.persistence

import com.faire.carts.proto.UnlistedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.UNLISTED_PRODUCT
import com.faire.common.applyIf
import com.faire.common.applyIfNotEmpty
import com.faire.common.applyIfNotNull
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

internal object UnlistedProductQueries :
    EntityWithTokenQueries<DbUnlistedProduct, UNLISTED_PRODUCT>(DbUnlistedProduct::class.java) {
    fun findByBrandTokenOrCartTokenAndState(
        session: ReadSession,
        brandToken: Token<BRAND>? = null,
        cartToken: Token<CART>? = null,
        states: List<UnlistedProduct.State> = listOf(),
    ): Set<DbUnlistedProduct> {
        return session.createYawnCriteria(DbUnlistedProductTable) { unlistedProduct ->
            applyIfNotNull(brandToken) { addEq(unlistedProduct.brandToken, it) }
            applyIfNotNull(cartToken) { addEq(unlistedProduct.cartToken, it) }
            applyIfNotEmpty(states) { addIn(unlistedProduct.state, it) }
        }.set()
    }

    fun findByBrandTokenAndState(
        session: ReadSession,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        state: UnlistedProduct.State? = null,
    ): Set<DbUnlistedProduct> {
        return session.createYawnCriteria(DbUnlistedProductTable) { unlistedProduct ->
            addEq(unlistedProduct.brandToken, brandToken)
            addEq(unlistedProduct.retailerToken, retailerToken)
            applyIfNotNull(state) { addEq(unlistedProduct.state, it) }
        }.set()
    }

    fun findByBrandOrderTokenAndState(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
        state: UnlistedProduct.State? = null,
    ): Set<DbUnlistedProduct> {
        return session.createYawnCriteria(DbUnlistedProductTable) { unlistedProduct ->
            addEq(unlistedProduct.brandOrderToken, brandOrderToken)
            applyIfNotNull(state) { addEq(unlistedProduct.state, it) }
        }.set()
    }

    fun findByBrandOrderToken(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
        states: List<UnlistedProduct.State> = listOf(),
    ): Set<DbUnlistedProduct> {
        return filterDeleted(session).applyFilter { unlistedProduct ->
            addEq(unlistedProduct.brandOrderToken, brandOrderToken)
            applyIfNotEmpty(states) { addIn(unlistedProduct.state, it) }
        }.set()
    }

    fun countByBrandTokenCartTokenAndState(
        session: ReadSession,
        brandOrderTokens: List<Token<BRAND_ORDER>>,
        states: List<UnlistedProduct.State> = listOf(),
    ): Set<UnlistedProductCountByBrandOrder> {
        return session.createYawnProjectedCriteria(DbUnlistedProductTable) { unlistedProduct ->
            addIn(unlistedProduct.brandOrderToken, brandOrderTokens)
            applyIfNotEmpty(states) { addIn(unlistedProduct.state, it) }

            project(
                UnlistedProductCountByBrandOrderProjection.create(
                    brandOrderToken = YawnProjections.groupBy(unlistedProduct.brandOrderToken),
                    count = YawnProjections.count(unlistedProduct.token),
                ),
            )
        }.set()
    }

    private fun filterDeleted(
        session: ReadSession,
        includeDeleted: Boolean = false,
    ): EntityYawnQueryBuilder<DbUnlistedProduct, DbUnlistedProductTableDefType> =
        session.createYawnCriteria(DbUnlistedProductTable) { unlistedProduct ->
            applyIf(!includeDeleted) { addNotEq(unlistedProduct.state, UnlistedProduct.State.DELETED) }
        }
}

@YawnProjection
data class UnlistedProductCountByBrandOrder(
    val brandOrderToken: Token<BRAND_ORDER>?,
    val count: Long,
)
