package com.faire.catalogs.taxonomy.queries

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeTable
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object CatalogsTaxonomyQueries {

    fun findAttributeByTokenOrNull(
        session: ReadSession,
        token: Token<TAXONOMY_ATTRIBUTE>,
    ): DbCatalogTaxonomyAttribute? {
        return session.createYawnCriteria(DbCatalogTaxonomyAttributeTable) { table ->
            addEq(table.token, token)
            addEq(table.deleted, false)
        }.uniqueResult()
    }

    fun findAttributeByToken(
        session: ReadSession,
        token: Token<TAXONOMY_ATTRIBUTE>,
    ): DbCatalogTaxonomyAttribute {
        return findAttributeByTokenOrNull(session, token) ?: throw notFound(token)
    }
}
