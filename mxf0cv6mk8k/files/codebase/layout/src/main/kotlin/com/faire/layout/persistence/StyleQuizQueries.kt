package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.STYLE_QUIZ
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

internal object StyleQuizQueries : EntityWithTokenQueries<DbStyleQuiz, STYLE_QUIZ>(DbStyleQuiz::class.java) {
    @YawnProjection
    data class StoreTypeByRetailerTokenProjection(
        val retailerToken: Token<RETAILER>,
        val storeType: String?,
    )

    fun findStoreTypeByRetailerTokens(
        session: ReadSession,
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, String?> {
        // Main query to get store type for a retailer, looking only at the latest row for each retailer.
        return session.createYawnProjectedCriteria(DbStyleQuizTable) { outerQuizzes ->
            addIn(outerQuizzes.retailerToken, retailerTokens)

            // Subquery to get latest row for a retailer.
            val latestFromRetailerIdQuery = createProjectedSubQuery(DbStyleQuizTable.forSubQuery()) { innerQuizzes ->
                addEq(innerQuizzes.retailerToken, outerQuizzes.retailerToken)
                project(YawnProjections.max(innerQuizzes.sourceUpdatedAt))
            }

            addEq(outerQuizzes.sourceUpdatedAt, latestFromRetailerIdQuery)

            project(
                StyleQuizQueries_StoreTypeByRetailerTokenProjectionProjection.create(
                    retailerToken = outerQuizzes.retailerToken,
                    storeType = outerQuizzes.storeType,
                ),
            )
        }.list()
            .associate { it.retailerToken to it.storeType }
    }

    fun findLatestStoreType(session: ReadSession, retailerToken: Token<RETAILER>): String? {
        return session.createYawnProjectedCriteria(DbStyleQuizTable) { row ->
            addEq(row.retailerToken, retailerToken)
            project(row.storeType)
        }.maxBy { sourceUpdatedAt }
    }
}
