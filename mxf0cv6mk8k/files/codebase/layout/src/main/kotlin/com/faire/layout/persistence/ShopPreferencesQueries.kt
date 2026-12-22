package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection

internal object ShopPreferencesQueries :
    EntityWithTokenQueries<DbShopPreferences, BRAND>(DbShopPreferences::class.java) {
    fun findBrandsAllowingSamples(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbShopPreferencesTable) { shopPreferences ->
            addIn(shopPreferences.brandToken, brandTokens)
            addEq(shopPreferences.allowsSampleRequests, true)
            project(shopPreferences.brandToken)
        }.set()
    }

    fun findBrandsEnforcingRestrictionsOnFaireDirect(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbShopPreferencesTable) { shopPreferences ->
            addIn(shopPreferences.brandToken, brandTokens)
            addEq(shopPreferences.enforcesRestrictionsOnFaireDirect, true)
            project(shopPreferences.brandToken)
        }.set()
    }

    fun shouldHidePreorderableProducts(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        return session.createYawnProjectedCriteria(DbShopPreferencesTable) { shopPreferences ->
            addIn(shopPreferences.brandToken, brandTokens)
            project(
                ShopPreferencesQueries_QueryResultProjection.create(
                    brandToken = shopPreferences.brandToken,
                    hidePreorderableProducts = shopPreferences.hidePreorderableProducts,
                ),
            )
        }.list().associate { it.brandToken to it.hidePreorderableProducts }
    }

    fun shouldHidePreorderableProducts(session: ReadSession, brandToken: Token<BRAND>): Boolean? {
        return session.createYawnProjectedCriteria(DbShopPreferencesTable) { shopPreferences ->
            addEq(shopPreferences.brandToken, brandToken)

            project(shopPreferences.hidePreorderableProducts)
        }.uniqueResult()
    }

    @YawnProjection
    data class QueryResult(
        val brandToken: Token<BRAND>,
        val hidePreorderableProducts: Boolean,
    )
}
