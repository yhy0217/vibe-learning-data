package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CustomLeadTimeBoundsFetcher @Inject constructor(
    private val transactor: Transactor,
) {
    fun get(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, CustomLeadTimeBounds> {
        return transactor.callReplicaReadOnly { session -> findByProductTokens(session, productTokens) }
    }

    fun getInSession(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, CustomLeadTimeBounds> {
        return findByProductTokens(session, productTokens)
    }

    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, CustomLeadTimeBounds> {
        return ProductLeadTimeQueries.findByProductTokens(session, productTokens)
            .mapValues { (_, dbLeadTime) ->
                CustomLeadTimeBounds(
                    lowerBoundDays = dbLeadTime.lowerBoundLeadTimeDays,
                    upperBoundDays = dbLeadTime.upperBoundLeadTimeDays,
                )
            }
    }
}
