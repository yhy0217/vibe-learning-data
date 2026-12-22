// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.ReducedTaxRate
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.Yawn.Companion.createProjectedDetachedCriteria

object ProductTaxProfileQueries : EntityQueries<DbProductTaxProfile>(DbProductTaxProfile::class.java) {

    // At launch, we're assuming each product tax profile only has one reduced rate
    fun singleOrNullByReducedRate(session: ReadSession, reducedTaxRate: ReducedTaxRate): DbProductTaxProfile? {
        val productTaxProfileIdsSubquery = createProjectedDetachedCriteria(DbProductTaxProfileEntryTable) { entries ->
            addEq(entries.reducedTaxRate, reducedTaxRate)
            project(entries.productTaxProfile.foreignKey)
        }.distinct()

        return session.createYawnCriteria(DbProductTaxProfileTable) { taxProfiles ->
            addIn(taxProfiles.id, productTaxProfileIdsSubquery)
        }.uniqueResult()
    }

    fun singleOrNullByReducedRatesHash(session: ReadSession, reducedRatesHash: ByteArray): DbProductTaxProfile? {
        return session.createYawnCriteria(DbProductTaxProfileTable) { taxProfiles ->
            addEq(taxProfiles.reduceRatesSha256Hash, reducedRatesHash)
        }.uniqueResult()
    }

    fun findByReducedRatesHashes(
        session: ReadSession,
        reducedRatesHashes: Collection<ByteArray>,
    ): List<DbProductTaxProfile> {
        if (reducedRatesHashes.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbProductTaxProfileTable) { taxProfiles ->
            addIn(taxProfiles.reduceRatesSha256Hash, reducedRatesHashes)
        }.list()
    }
}
