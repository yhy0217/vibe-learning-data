package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjection

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object FaireBrandProductOptionQueries :
    EntityWithTokenQueries<DbFaireBrandProductOption, PRODUCT_OPTION>(DbFaireBrandProductOption::class.java) {

    fun findPersistedTokens(session: ReadSession, tokens: Set<Token<PRODUCT_OPTION>>): Set<Token<PRODUCT_OPTION>> {
        val persistedTokens = mutableSetOf<Token<PRODUCT_OPTION>>()
        for (tokenChunk in tokens.chunked(50)) {
            persistedTokens += session.createYawnProjectedCriteria(DbFaireBrandProductOptionTable) { faireBrandProductOptions ->
                addIn(faireBrandProductOptions.token, tokenChunk)
                project(faireBrandProductOptions.token)
            }.set()
        }
        return persistedTokens
    }

    fun findTokensByBrandOrderToken(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
    ): List<Token<PRODUCT_OPTION>> {
        return session.createYawnProjectedCriteria(DbFaireBrandOrderItemTable) { brandOrderItems ->
            val brandOrders = join(brandOrderItems.brand_order)
            addEq(brandOrders.token, brandOrderToken)
            project(brandOrderItems.product_option_token)
        }.list()
    }

    fun findForSkuMatching(
        session: ReadSession,
        brandToken: Token<BRAND>,
        excludeOptionLifecycleStates: Collection<Product.LifecycleState>,
        excludeProductLifecycleStates: Collection<Product.LifecycleState>,
        skusToInclude: Set<String>,
    ): List<FaireBrandProductOptionSkuMatchInfo> {
        return session.createYawnProjectedCriteria(DbFaireBrandProductOptionTable) { faireBrandProductOptions ->
            val faireProducts = join(faireBrandProductOptions.product)
            addEq(faireProducts.brand_token, brandToken)
            addNotIn(faireBrandProductOptions.lifecycle_state2, excludeOptionLifecycleStates)
            addNotIn(faireProducts.lifecycle_state2, excludeProductLifecycleStates)
            if (skusToInclude.isNotEmpty()) {
                addIn(faireBrandProductOptions.sku, skusToInclude)
            }
            project(
                FaireBrandProductOptionQueries_FaireBrandProductOptionSkuMatchInfoProjection.create(
                    faireBrandProductOptions.id,
                    faireBrandProductOptions.token,
                    faireBrandProductOptions.sku,
                ),
            )
        }.list()
    }

    fun countByBrandTokenExcludingLifecycleStates(
        session: ReadSession,
        brandToken: Token<BRAND>,
        excludeOptionLifecycleStates: Collection<Product.LifecycleState>,
        excludeProductLifecycleStates: Collection<Product.LifecycleState>,
    ): Long {
        return session.createYawnCriteria(DbFaireBrandProductOptionTable) { faireBrandProductOptions ->
            val faireProducts = join(faireBrandProductOptions.product)
            addEq(faireProducts.brand_token, brandToken)
            addNotIn(faireBrandProductOptions.lifecycle_state2, excludeOptionLifecycleStates)
            addNotIn(faireProducts.lifecycle_state2, excludeProductLifecycleStates)
        }.rowCount()
    }

    @YawnProjection
    data class FaireBrandProductOptionSkuMatchInfo(
        val id: Id<DbFaireBrandProductOption>,
        val token: Token<PRODUCT_OPTION>,
        val sku: String?,
    )
}
