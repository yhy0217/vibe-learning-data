package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandExclusivityMinimumQueries : EntityQueries<DbBrandExclusivityMinimum>(
    DbBrandExclusivityMinimum::class.java,
) {
    fun findBrandExclusivityMinimums(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): List<DbBrandExclusivityMinimum> {
        return session.createYawnCriteria(DbBrandExclusivityMinimumTable) { brandExclusivityMinimum ->
            addIn(brandExclusivityMinimum.brandToken, brandTokens)
            addIsNull(brandExclusivityMinimum.deletedAt)
        }.list()
    }
}
