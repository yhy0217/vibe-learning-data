package com.faire.catalogs.persistence.tax.queries

import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCodeTable
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object TaxonomyTypeAvalaraTaxCodeQueries {
    fun findByTaxonomyTypeTokenOrNull(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): DbTaxonomyTypeAvalaraTaxCode? {
        return session.createYawnCriteria(DbTaxonomyTypeAvalaraTaxCodeTable) { t ->
            addEq(t.taxonomyTypeToken, taxonomyTypeToken)
        }.uniqueResult()
    }

    fun findAll(
        session: ReadSession,
    ): List<DbTaxonomyTypeAvalaraTaxCode> {
        return session.createYawnCriteria(DbTaxonomyTypeAvalaraTaxCodeTable).list()
    }
}
