package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object TaxonomyTypeQueries : EntityWithTokenQueries<DbTaxonomyType, TAXONOMY_TYPE>(DbTaxonomyType::class.java) {
    fun getTypeByEnglishNameOrNull(session: ReadSession, name: String): DbTaxonomyType? {
        return session.createYawnCriteria(DbTaxonomyTypeTable) { row ->
            addEq(row.name, name)
            addEq(row.deleted, false)
        }.first()
    }

    fun getTypesByEnglishGroupName(session: ReadSession, groupName: String): List<DbTaxonomyType> {
        return session.createYawnCriteria(DbTaxonomyTypeTable) { row ->
            addEq(row.groupName, groupName)
            addEq(row.deleted, false)
        }.list()
    }

    fun findByGroupNames(session: ReadSession, groupNames: Collection<String>): List<DbTaxonomyType> {
        return session.createYawnCriteria(DbTaxonomyTypeTable) { row ->
            addIn(row.groupName, groupNames)
            addEq(row.deleted, false)
        }.list()
    }

    fun findLocalizedDataByTokens(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_TYPE>>,
    ): List<DbTaxonomyType.DbLocalizedData> {
        return session.createYawnCriteria(DbTaxonomyType_DbLocalizedDataTable) { row ->
            addIn(row.cid.taxonomyTypeToken, tokens)
        }.list()
    }
}
