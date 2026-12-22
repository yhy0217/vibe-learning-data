package com.faire.pos

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.common.filterNotNullValues
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections

internal object RetailerPosProductOptionInventoryQueries : EntityQueries<DbRetailerPosProductOptionInventory>(
    entityClass = DbRetailerPosProductOptionInventory::class.java,
) {
    fun getInventoryForProducts(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Long> {
        return session.createYawnProjectedCriteria(DbRetailerPosProductOptionInventoryTable) { inventoryRecords ->
            addEq(inventoryRecords.cid.retailerToken, retailerToken)
            addIn(inventoryRecords.cid.productToken, productTokens)
            project(
                YawnProjections.pair(
                    YawnProjections.groupBy(inventoryRecords.cid.productToken),
                    YawnProjections.sum(inventoryRecords.inventoryCount),
                ),
            )
        }.list().toMap().filterNotNullValues()
    }

    fun findOnHandByProductOptionToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerPosLinkToken: Token<RETAILER_POS_RETAILER_LINK>,
        productToken: Token<PRODUCT>,
    ): Map<Token<PRODUCT_OPTION>, Long> {
        val linkedOptionTokens = RetailerPosProductOptionMatchQueries.findLinkedProductOptionTokens(
            session = session,
            retailerToken = retailerToken,
            retailerPosLinkToken = retailerPosLinkToken,
            productToken = productToken,
        )
        if (linkedOptionTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbRetailerPosProductOptionInventoryTable) { inventoryRecords ->
            addEq(inventoryRecords.cid.retailerToken, retailerToken)
            addEq(inventoryRecords.cid.productToken, productToken)
            addIsNotNull(inventoryRecords.inventoryCount)
            addIn(inventoryRecords.cid.productOptionToken, linkedOptionTokens)
            project(
                YawnProjections.pair(
                    inventoryRecords.cid.productOptionToken,
                    inventoryRecords.inventoryCount,
                ),
            )
        }.maxResults(linkedOptionTokens.size)
            .list()
            .toMap()
            .filterNotNullValues()
    }
}
