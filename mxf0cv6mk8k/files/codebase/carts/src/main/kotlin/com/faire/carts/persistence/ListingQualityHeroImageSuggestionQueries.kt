package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.hibernate.sql.JoinType

internal object ListingQualityHeroImageSuggestionQueries {
    fun findByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbListingQualityHeroImageSuggestion> {
        return session.createYawnCriteria(DbListingQualityHeroImageSuggestionTable) { suggestions ->
            addEq(suggestions.productToken, productToken)
        }.list()
    }

    fun getActiveSuggestionsByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbListingQualityHeroImageSuggestion> {
        return session.createYawnCriteria(DbListingQualityHeroImageSuggestionTable) { suggestions ->
            join(suggestions.suggestedImage, joinType = JoinType.LEFT_OUTER_JOIN)
            addIn(suggestions.productToken, productTokens)
        }.list()
    }
}
