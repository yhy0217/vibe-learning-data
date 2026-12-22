package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.carts.persistence.DbRetailerFlattened
import com.faire.carts.persistence.DbRetailerFlattenedTable
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnLockMode
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Recomputes the flattened [CartRetailer] projection for a set of retailers and writes it to `retailers_flattened`.
 *
 * `retailers_flattened` is the only table written here, so it is the only table that is locked: the retailer tables are
 * read without a lock and marked read-only so Hibernate cannot flush changes back to them.
 */
@Singleton
internal class RetailerFlattenedUpserter @Inject constructor(
    private val dbRetailerFlattenedFactory: DbRetailerFlattened.Factory,
) {
    fun upsert(session: WriteSession, retailerTokens: Collection<Token<RETAILER>>) {
        if (retailerTokens.isEmpty()) return

        val retailers = RetailerQueries.loadCartRetailers(session, retailerTokens)
        if (retailers.isEmpty()) return

        val dbRetailersFlattened = retailers.asSequence()
            .map { it.token }
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerFlattenedTable) { retailersFlattened ->
                    addIn(retailersFlattened.token, chunk)
                }
                    .setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
                    .list()
            }
            .associateBy { it.token }

        val (retailersToUpdate, retailersToInsert) = retailers.partition { it.token in dbRetailersFlattened }

        for (retailer in retailersToUpdate) {
            val dbRetailerFlattened = dbRetailersFlattened.getValue(retailer.token)
            dbRetailerFlattened.cartRetailer = retailer
            session.update(dbRetailerFlattened)
        }

        for (retailer in retailersToInsert) {
            dbRetailerFlattenedFactory.create(session, retailer.token, retailer)
        }
    }
}
