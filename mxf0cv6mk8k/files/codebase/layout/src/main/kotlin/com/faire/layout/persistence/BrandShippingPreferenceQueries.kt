package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

internal object BrandShippingPreferenceQueries {
    /** Matches the chunk size shipping uses for the same table in its own `BrandShippingPreferenceQueries`. */
    const val CHUNK_SIZE = 250

    /**
     * Returns the brands, among those given, whose shipping preferences mark them as whitelisted for DDP
     * (delivered duty paid). Brands with no replicated preference row are absent from the result.
     *
     * [brandTokens] is chunked because the interface this serves takes an unbounded set — the monolith's cart and
     * checkout callers pass every brand in an order — and an unbounded `IN` predicate risks exceeding the
     * database's bind-parameter limit.
     */
    fun ddpWhitelistedBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return brandTokens.chunked(CHUNK_SIZE).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbBrandShippingPreferenceTable) { preference ->
                addIn(preference.brandToken, chunk.toSet())
                addEq(preference.ddpWhitelisted, true)
                project(preference.brandToken)
            }.set()
        }
    }
}
