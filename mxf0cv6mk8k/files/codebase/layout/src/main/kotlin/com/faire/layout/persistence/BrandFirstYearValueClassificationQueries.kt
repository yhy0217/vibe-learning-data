package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandFirstYearValueClassificationQueries {
    fun getBrandFirstYearValueClassification(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandFirstYearValueClassification? {
        return session.createYawnCriteria(DbBrandFirstYearValueClassificationTable) { classifications ->
            addEq(classifications.brandToken, brandToken)
        }.uniqueResult()
    }
}
