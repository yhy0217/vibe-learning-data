package com.faire.layout.replication

import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.persistence.DbBrandOrder
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.proximity_insight.BrandOrderedH3CellMapUpdater
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.orders.events.BrandOrderEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandOrderEventConsumer @Inject constructor(
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
    private val brandOrderedH3CellMapUpdater: BrandOrderedH3CellMapUpdater,
) : BatchReplicatedExposedEntityEventConsumer<DbBrandOrder, BrandOrderEvent, TokenType.BRAND_ORDER>() {
    override fun afterCommit(events: List<BrandOrderEvent>) {
        val retailerTokens = events.mapToSet { it.retailerToken }
        val retailerTokenAndLastOrderAtPairs = transactor.callPrimaryReadOnly { session ->
            RetailerQueries.getTokenAndLastOrderAtPairs(session, retailerTokens)
        }
        retailerOrderedBrandsCache.invalidateAll(retailerTokenAndLastOrderAtPairs)

        val brandOrders = transactor.callPrimaryReadOnly { session ->
            BrandOrderQueries.findProximityInsightRowsByTokens(session, events.mapToSet { it.token })
        }
        brandOrderedH3CellMapUpdater.recordQualifyingOrders(brandOrders)
    }
}
