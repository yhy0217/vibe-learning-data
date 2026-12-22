package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerGooglePlace
import com.faire.layout.persistence.RetailerGooglePlaceQueries
import com.faire.persistence.ReadSession
import com.faire.retailers.knowledge_graph.RetailerGooglePlaceEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerGooglePlaceEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbRetailerGooglePlace, RetailerGooglePlaceEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: RetailerGooglePlaceEvent,
    ): DbRetailerGooglePlace? {
        return RetailerGooglePlaceQueries.singleOrNullByRetailerAndRetailerStoreToken(
            session,
            event.retailerToken,
            event.retailerStoreToken,
        )
    }
}
