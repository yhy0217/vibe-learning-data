package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

internal object RetailerPurchasedProductQueries {
    data class BrandJourneyRow(val hasOrdered: Boolean, val anchor: DateTime?)

    @YawnProjection
    data class PurchaseStateAnchor(val purchaseState: RetailerPurchasedProductPurchaseState, val anchor: DateTime?)

    fun findBrandJourneyRowByRetailerAndBrand(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): BrandJourneyRow {
        val rows = session.createYawnProjectedCriteria(DbRetailerPurchasedProductTable) { purchases ->
            addEq(purchases.cid.retailerToken, retailerToken)
            addEq(purchases.brandToken, brandToken)
            addIsNotNull(purchases.purchaseState)
            project(
                RetailerPurchasedProductQueries_PurchaseStateAnchorProjection.create(
                    purchaseState = YawnProjections.groupBy(purchases.purchaseState),
                    anchor = YawnProjections.max(purchases.lastOrderedAt),
                ),
            )
        }.maxResults(RetailerPurchasedProductPurchaseState.entries.size).list()
        return BrandJourneyRow(
            hasOrdered = rows.any { it.purchaseState == RetailerPurchasedProductPurchaseState.ORDERED },
            anchor = rows.asSequence().mapNotNull { it.anchor }.maxOrNull(),
        )
    }
}
