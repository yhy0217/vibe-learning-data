package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogKnownTariffCode
import com.faire.catalogs.persistence.replicated.entities.DbCatalogKnownTariffCodeTable
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object KnownTariffCodeQueries : EntityQueries<DbCatalogKnownTariffCode>(DbCatalogKnownTariffCode::class.java) {
    fun findOrNull(session: ReadSession, tariffCode: String): DbCatalogKnownTariffCode? {
        return session.createYawnCriteria(DbCatalogKnownTariffCodeTable) { knownTariffCode ->
            addEq(knownTariffCode.tariffCode, tariffCode)
        }.uniqueResult()
    }

    fun findAllByTariffCodes(session: ReadSession, tariffCodes: Collection<String>): List<DbCatalogKnownTariffCode> {
        if (tariffCodes.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogKnownTariffCodeTable) { knownTariffCode ->
            addIn(knownTariffCode.tariffCode, tariffCodes)
        }.list()
    }
}
