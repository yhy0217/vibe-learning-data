package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection

internal object ShopPreferencesQueries {
    fun getShowVerticalImageryByBrand(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        if (brandTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbShopPreferencesTable) { shopPreferences ->
            addIn(shopPreferences.brandToken, brandTokens)

            project(
                ShopPreferencesQueries_BrandVerticalImageryProjection.create(
                    brandToken = shopPreferences.brandToken,
                    shouldShowVerticalImagery = shopPreferences.shouldShowVerticalImagery,
                ),
            )
        }.list().associate { it.brandToken to it.shouldShowVerticalImagery }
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

    @YawnProjection
    internal data class BrandVerticalImagery(val brandToken: Token<BRAND>, val shouldShowVerticalImagery: Boolean)
}
