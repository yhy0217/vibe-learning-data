package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.yawn.project.YawnProjections

internal object BrandMinimumPreferencesQueries {
    const val IN_CLAUSE_CHUNK_SIZE = 2000

    /** Returns only brands with a replicated preference; callers apply the missing-row default. */
    fun findPreorderMinimumGroupingsByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, PreorderMinimumGrouping> {
        if (brandTokens.isEmpty()) return mapOf()
        return brandTokens.chunked(IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBrandMinimumPreferencesTable) { preferences ->
                addIn(preferences.brandToken, chunk)
                project(YawnProjections.pair(preferences.brandToken, preferences.preorderMinimumGrouping))
            }.maxResults(chunk.size).list()
        }.toMap()
    }
}
