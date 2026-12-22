package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

internal object RetailerPersonalizationSignalQueries : EntityQueries<DbRetailerPersonalizationSignal>(
    DbRetailerPersonalizationSignal::class.java,
) {
    fun findPrimaryGoogleStoreTypeByRetailerToken(
        session: ReadSession,
        retailerToken: Token<TokenType.RETAILER>,
    ): String? {
        return session.createYawnProjectedCriteria(DbRetailerPersonalizationSignalTable) { signal ->
            addEq(signal.retailerToken, retailerToken)
            addEq(signal.isPrimary, true)

            project(signal.googleStoreType)
        }.maxBy { updatedAt }
    }

    /**
     * Returns the distinct category paths the retailer selected during sign-up,
     * sourced from `retailer_personalization_signal_categories` joined to
     * `retailer_personalization_signals` by retailer token.
     */
    fun findSignUpCategoryPathsByRetailerToken(
        session: ReadSession,
        retailerToken: Token<TokenType.RETAILER>,
    ): Set<String> {
        val signalTokens = findSignalTokensByRetailerToken(session, retailerToken)
        if (signalTokens.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbRetailerPersonalizationSignalCategoryTable) { category ->
            addIn(category.retailerPersonalizationSignalToken, signalTokens)

            project(category.categoryPath)
        }.set()
    }

    fun findSignUpBrandsByRetailerToken(
        session: ReadSession,
        retailerToken: Token<TokenType.RETAILER>,
    ): Set<Token<BRAND>> {
        val signalTokens = findSignalTokensByRetailerToken(session, retailerToken)
        if (signalTokens.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbRetailerPersonalizationSignalBrandTable) { brand ->
            addIn(brand.retailerPersonalizationSignalToken, signalTokens)

            project(brand.brandToken)
        }.set()
    }

    private fun findSignalTokensByRetailerToken(
        session: ReadSession,
        retailerToken: Token<TokenType.RETAILER>,
    ): List<Token<TokenType.RETAILER_PERSONALIZATION_SIGNALS>> {
        return session.createYawnProjectedCriteria(DbRetailerPersonalizationSignalTable) { signal ->
            addEq(signal.retailerToken, retailerToken)

            project(signal.token)
        }.list()
    }
}
