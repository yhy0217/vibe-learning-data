package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBoardProduct
import com.faire.layout.persistence.DbRetailerBoardProductTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.boards.RetailerBoardEvent
import com.faire.yawn.query.YawnQueryOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Consumes a RetailerBoardEvent and maintains one DbRetailerBoardProduct row for each product on the board
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerBoardEventConsumer @Inject constructor(
    private val transactor: Transactor,
) : SingleEventConsumer<RetailerBoardEvent> {
    override fun consume(event: RetailerBoardEvent) {
        transactor.callPrimary { session ->
            val syncedProductTokens = mutableSetOf<Token<PRODUCT>>()

            session.createYawnCriteria(DbRetailerBoardProductTable) { retailerBoardProducts ->
                addEq(retailerBoardProducts.cid.retailerBoardToken, event.token)
                addEq(retailerBoardProducts.cid.retailerToken, event.retailerToken)
            }.doPaginated(
                pageSize = 200,
                orders = listOf { YawnQueryOrder.asc(cid.productToken) },
            ) { dbRows ->
                if (dbRows.isNotEmpty() && event.version < dbRows.first().sourceVersion) {
                    return@callPrimary
                }

                for (dbRow in dbRows) {
                    // If the board has been deleted or this product has been deleted from the board, mark the row as deleted
                    // Deleted boards cannot be undeleted on backend right now, so we don't have to worry about undeleting
                    if (event.deleted || dbRow.cid.productToken !in event.productTokens) {
                        dbRow.deleted = true
                    } else if (dbRow.deleted && dbRow.cid.productToken in event.productTokens) {
                        // If the board has been undeleted, mark the row as not deleted
                        dbRow.deleted = false
                    }

                    dbRow.sourceVersion = event.version
                    session.save(dbRow)
                }

                syncedProductTokens.addAll(dbRows.mapToSet { it.cid.productToken })
            }

            for (productToken in event.productTokens.minus(syncedProductTokens)) {
                DbRetailerBoardProduct.Factory.create(
                    session,
                    retailerBoardToken = event.token,
                    retailerToken = event.retailerToken,
                    productToken = productToken,
                    deleted = event.deleted,
                    sourceVersion = event.version,
                )
            }
        }
    }
}
