package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductTaxonomyTypeSource
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductTaxonomyTypeSourceTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductTaxonomyTypeSourceQueries {
    fun getOrNull(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductTaxonomyTypeSource? {
        return session.createYawnCriteria(DbCatalogProductTaxonomyTypeSourceTable) { sources ->
            addEq(sources.productToken, productToken)
        }.uniqueResult()
    }
}
