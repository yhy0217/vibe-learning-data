package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import org.hibernate.sql.JoinType

internal object ListingQualityHeroImageSuggestionQueries {
    fun getActiveSuggestionsByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbLayoutListingQualityHeroImageSuggestion> {
        return session.createYawnCriteria(DbLayoutListingQualityHeroImageSuggestionTable) { suggestions ->
            join(suggestions.suggestedImage, joinType = JoinType.LEFT_OUTER_JOIN)
            addIn(suggestions.productToken, productTokens)
            addEq(suggestions.state, ACTIVE)
        }.list()
    }
}
