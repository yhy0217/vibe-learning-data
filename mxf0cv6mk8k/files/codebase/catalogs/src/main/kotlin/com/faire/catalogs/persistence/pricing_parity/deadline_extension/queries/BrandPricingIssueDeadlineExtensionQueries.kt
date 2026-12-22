package com.faire.catalogs.persistence.pricing_parity.deadline_extension.queries

import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtension
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtensionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_DEADLINE_EXTENSION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

@TagProductArea(ProductArea.PRICING_PARITY)
object BrandPricingIssueDeadlineExtensionQueries :
    EntityWithTokenQueries<DbBrandPricingIssueDeadlineExtension, BRAND_PRICING_ISSUE_DEADLINE_EXTENSION>(
        DbBrandPricingIssueDeadlineExtension::class.java,
    ) {

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<DbBrandPricingIssueDeadlineExtension> {
        return session.createYawnCriteria(DbBrandPricingIssueDeadlineExtensionTable) { extensions ->
            addEq(extensions.brandToken, brandToken)
            orderDesc(extensions.createdAt)
            orderDesc(extensions.token)
        }.maxResults(maxResults).list()
    }

    fun findByCycleToken(
        session: ReadSession,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        maxResults: Int,
    ): List<DbBrandPricingIssueDeadlineExtension> {
        return session.createYawnCriteria(DbBrandPricingIssueDeadlineExtensionTable) { extensions ->
            addEq(extensions.cycleToken, cycleToken)
            orderDesc(extensions.createdAt)
            orderDesc(extensions.token)
        }.maxResults(maxResults).list()
    }

    fun findCycleTokensWithExtensions(
        session: ReadSession,
        cycleTokens: Collection<Token<BRAND_PRICING_ISSUE_CYCLE>>,
    ): Set<Token<BRAND_PRICING_ISSUE_CYCLE>> {
        if (cycleTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbBrandPricingIssueDeadlineExtensionTable) { extensions ->
            addIn(extensions.cycleToken, cycleTokens)
            project(extensions.cycleToken)
        }.set()
    }

    fun findOldestByCycleToken(
        session: ReadSession,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
    ): DbBrandPricingIssueDeadlineExtension? {
        return session.createYawnCriteria(DbBrandPricingIssueDeadlineExtensionTable) { extensions ->
            addEq(extensions.cycleToken, cycleToken)
            orderAsc(extensions.createdAt)
            orderAsc(extensions.token)
        }.maxResults(1).uniqueResult()
    }
}
