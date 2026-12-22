package com.faire.catalogs.persistence.tax.queries

import com.faire.catalogs.persistence.tax.entities.DbCatalogProductTaxProfile
import com.faire.catalogs.persistence.tax.entities.DbCatalogProductTaxProfileTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductTaxProfileQueries {
    fun singleByReducedRateHashOrNull(
        session: ReadSession,
        reducedRateHash: ByteArray,
    ): DbCatalogProductTaxProfile? {
        return session.createYawnCriteria(DbCatalogProductTaxProfileTable) { taxProfile ->
            addEq(taxProfile.reduceRatesSha256Hash, reducedRateHash)
        }.uniqueResult()
    }

    fun existsWithReducedRateHash(
        session: ReadSession,
        reducedRateHash: ByteArray,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductTaxProfileTable) { taxProfile ->
            addEq(taxProfile.reduceRatesSha256Hash, reducedRateHash)
        }.exists()
    }

    fun findByReducedRateHashes(
        session: ReadSession,
        reducedRateHashes: Collection<ByteArray>,
    ): List<DbCatalogProductTaxProfile> {
        if (reducedRateHashes.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbCatalogProductTaxProfileTable) { taxProfile ->
            addIn(taxProfile.reduceRatesSha256Hash, reducedRateHashes)
        }.list()
    }
}
