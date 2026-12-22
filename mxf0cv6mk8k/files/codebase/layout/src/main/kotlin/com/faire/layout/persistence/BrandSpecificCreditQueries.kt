package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.RETAILER
import com.faire.common.filterNotNullKeys
import com.faire.common.filterNotNullValues
import com.faire.common.mapToSet
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandSpecificCredit
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

internal object BrandSpecificCreditQueries :
    EntityWithTokenQueries<DbBrandSpecificCredit, BRAND_SPECIFIC_CREDIT>(DbBrandSpecificCredit::class.java) {
    fun findNonExpiredWithExclusivityAgreementForBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        now: DateTime,
    ): List<DbBrandSpecificCredit> {
        return session.createYawnCriteria(DbBrandSpecificCreditTable) { credits ->
            addIn(credits.brandToken, brandTokens)
            addGt(credits.expiresAt, now)
            addIsNotNull(credits.exclusivityAgreementToken)
        }.list()
    }

    fun findNonExpiredExclusivityCreditsWithBalanceForBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        now: DateTime,
    ): List<DbBrandSpecificCredit> {
        val nonExpiredCredits = findNonExpiredWithExclusivityAgreementForBrands(
            session = session,
            brandTokens = brandTokens,
            now = now,
        )
        val usedAmounts = getUsedAmounts(session = session, creditTokens = nonExpiredCredits.mapToSet { it.token })

        return nonExpiredCredits.filter { it.amountMinor > (usedAmounts[it.token] ?: 0L) }
    }

    fun findNonExpiredByRetailerAndBrand(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        type: BrandSpecificCredit.BrandSpecificCreditType?,
        now: DateTime,
    ): List<DbBrandSpecificCredit> {
        return session.createYawnCriteria(DbBrandSpecificCreditTable) { credits ->
            addEq(credits.retailerToken, retailerToken)
            addEq(credits.brandToken, brandToken)
            if (type != null) {
                addEq(credits.type, type)
            }
            addGt(credits.expiresAt, now)
        }.list()
    }

    fun getUnusedAmounts(
        session: ReadSession,
        credits: List<DbBrandSpecificCredit>,
    ): Map<Token<BRAND_SPECIFIC_CREDIT>, Long> {
        val usedAmounts = getUsedAmounts(session = session, creditTokens = credits.mapToSet { it.token })
        return credits.associate { it.token to it.amountMinor - (usedAmounts[it.token] ?: 0L) }
    }

    private fun getUsedAmounts(
        session: ReadSession,
        creditTokens: Set<Token<BRAND_SPECIFIC_CREDIT>>,
    ): Map<Token<BRAND_SPECIFIC_CREDIT>, Long> {
        val appliedAmounts = BrandDiscountQueries.getAppliedCreditAmounts(
            session = session,
            creditTokens = creditTokens,
        )
        if (appliedAmounts.isEmpty()) return mapOf()

        val childCreditAmounts = getChildCreditAmounts(session = session, parentCreditTokens = appliedAmounts.keys)
        return appliedAmounts.mapValues { (creditToken, appliedAmount) ->
            appliedAmount + (childCreditAmounts[creditToken] ?: 0L)
        }
    }

    private fun getChildCreditAmounts(
        session: ReadSession,
        parentCreditTokens: Set<Token<BRAND_SPECIFIC_CREDIT>>,
    ): Map<Token<BRAND_SPECIFIC_CREDIT>, Long> {
        if (parentCreditTokens.isEmpty()) return mapOf()

        return parentCreditTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBrandSpecificCreditTable) { credits ->
                addIn(credits.parentCreditToken, chunk)
                project(
                    YawnProjections.pair(
                        YawnProjections.groupBy(credits.parentCreditToken),
                        YawnProjections.sum(credits.amountMinor),
                    ),
                )
            }.list()
        }.toMap().filterNotNullKeys().filterNotNullValues()
    }
}
