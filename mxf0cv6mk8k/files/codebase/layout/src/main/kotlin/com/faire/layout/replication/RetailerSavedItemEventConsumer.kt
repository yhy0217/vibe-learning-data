package com.faire.layout.replication

import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerSavedProduct
import com.faire.layout.persistence.DbRetailerSavedProductTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.boards.RetailerSavedItemEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Consumes a RetailerSavedItemEvent and maintains one DbRetailerSavedProduct row per (retailer, product),
 * independent of board/collection membership - this is what lets layout know a product is favorited even
 * when it's an orphan save with no board, unlike RetailerBoardEventConsumer/DbRetailerBoardProduct.
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerSavedItemEventConsumer @Inject constructor(
    private val transactor: Transactor,
) : SingleEventConsumer<RetailerSavedItemEvent> {
    override fun consume(event: RetailerSavedItemEvent) {
        transactor.callPrimary { session ->
            val dbRow = session.createYawnCriteria(DbRetailerSavedProductTable) { retailerSavedProducts ->
                addEq(retailerSavedProducts.cid.retailerToken, event.retailerToken)
                addEq(retailerSavedProducts.cid.productToken, event.productToken)
            }.uniqueResult()

            if (dbRow != null) {
                if (event.version < dbRow.sourceVersion) {
                    return@callPrimary
                }
                dbRow.deleted = event.deleted
                dbRow.sourceVersion = event.version
                session.save(dbRow)
            } else {
                DbRetailerSavedProduct.Factory.create(
                    session,
                    retailerToken = event.retailerToken,
                    productToken = event.productToken,
                    deleted = event.deleted,
                    sourceVersion = event.version,
                )
            }
        }
    }
}
