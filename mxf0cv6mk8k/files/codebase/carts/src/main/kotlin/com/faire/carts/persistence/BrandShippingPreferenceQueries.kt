package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandShippingPreferenceQueries {
    // Projects ddpWhitelisted eagerly, within the query itself, so callers never hold a
    // DbBrandShippingPreference (Hibernate entity) past the session that loaded it.
    fun getDdpWhitelistedByBrandToken(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        if (brandTokens.isEmpty()) return mapOf()

        return brandTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandShippingPreferenceTable) { brandShippingPreference ->
                    addIn(brandShippingPreference.brandToken, chunk)
                }.list()
            }
            .associate { it.brandToken to it.ddpWhitelisted }
    }
}
