package com.faire.catalogs.persistence.pricing_parity.cooldown.queries

import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldownTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import org.joda.time.DateTime

private const val BRAND_IN_CHUNK_SIZE = 500

object BrandPricingIssueCooldownQueries {
    fun singleOrNullByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandPricingIssueCooldown? {
        return session.createYawnCriteria(DbBrandPricingIssueCooldownTable) { cooldowns ->
            addEq(cooldowns.brandToken, brandToken)
        }.uniqueResult()
    }

    fun findByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): List<DbBrandPricingIssueCooldown> {
        return brandTokens.chunked(BRAND_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbBrandPricingIssueCooldownTable) { cooldowns ->
                addIn(cooldowns.brandToken, chunk)
            }.list()
        }
    }

    fun findBrandTokensWithNextExpirationAtOrBefore(
        session: ReadSession,
        now: DateTime,
        maxResults: Int,
    ): List<Token<BRAND>> {
        if (maxResults <= 0) return listOf()
        return session.createYawnProjectedCriteria(DbBrandPricingIssueCooldownTable) { cooldowns ->
            addLe(cooldowns.nextExpirationAt, now)
            orderAsc(cooldowns.nextExpirationAt)
            orderAsc(cooldowns.brandToken)
            project(cooldowns.brandToken)
        }.maxResults(maxResults).list()
    }
}
