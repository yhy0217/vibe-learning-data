package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbMarketListRetailerBrand
import com.faire.layout.persistence.DbMarketListRetailerBrandTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.boards.MarketListRetailerBrandEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class MarketListRetailerBrandEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbMarketListRetailerBrand, MarketListRetailerBrandEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: MarketListRetailerBrandEvent,
    ): DbMarketListRetailerBrand? {
        return session.createYawnCriteria(DbMarketListRetailerBrandTable) { marketListRetailerBrands ->
            addEq(marketListRetailerBrands.brandToken, event.brandToken)
            addEq(marketListRetailerBrands.retailerToken, event.retailerToken)
            addEq(marketListRetailerBrands.eventType, event.eventType)
        }.uniqueResult()
    }
}
