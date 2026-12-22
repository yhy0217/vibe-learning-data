package com.faire.catalogs.web_bridge.persistence.events

import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeSkippedProduct
import com.faire.catalogs.web_bridge.persistence.queries.WebBridgeSkippedProductQueries
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.event.brands.web_bridge.WebBridgeSkippedProductEvent
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeSkippedProductEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogWebBridgeSkippedProduct, WebBridgeSkippedProductEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: WebBridgeSkippedProductEvent,
    ): DbCatalogWebBridgeSkippedProduct? {
        return WebBridgeSkippedProductQueries.findByIdOrNull(session, event.skippedProductId)
    }
}
