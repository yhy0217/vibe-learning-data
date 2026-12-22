package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerPersonalizationSignalCategoryTable
import com.faire.layout.persistence.DbRetailerPersonalizationSignalTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.recommendations.StyleQuizRecommendations
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_STYLE_QUIZ)
class LayoutStyleQuizRecommendations @Inject internal constructor(
    private val transactor: Transactor,
) : StyleQuizRecommendations {
    @Deprecated("Superseded by retailer personalization signals")
    override fun findPathIdentifiersByRetailerToken(
        retailerToken: Token<RETAILER>,
    ): Set<String> {
        return transactor.callReplicaReadOnly { session ->
            findPathIdentifiersByRetailerToken(session, retailerToken)
        }
    }

    @Deprecated("Superseded by retailer personalization signals")
    private fun findPathIdentifiersByRetailerToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Set<String> {
        val latestSignalToken = session.createYawnCriteria(DbRetailerPersonalizationSignalTable) { row ->
            addEq(row.retailerToken, retailerToken)
            addEq(row.isPrimary, true)
        }.maxBy { updatedAt }?.token ?: return setOf()

        return session.createYawnCriteria(DbRetailerPersonalizationSignalCategoryTable) { row ->
            addEq(row.retailerPersonalizationSignalToken, latestSignalToken)
        }.list()
            .mapToSet { it.categoryPath }
    }
}
