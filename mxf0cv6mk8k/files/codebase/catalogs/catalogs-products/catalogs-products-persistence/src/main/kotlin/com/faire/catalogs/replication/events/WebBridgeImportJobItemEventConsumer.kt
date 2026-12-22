package com.faire.catalogs.replication.events

import com.faire.catalogs.persistence.queries.WebBridgeImportJobItemQueries
import com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItem
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.event.brands.web_bridge.WebBridgeImportJobItemEvent
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeImportJobItemEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogWebBridgeImportJobItem, WebBridgeImportJobItemEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: WebBridgeImportJobItemEvent,
    ): DbCatalogWebBridgeImportJobItem? {
        return WebBridgeImportJobItemQueries.findByTokenOrNull(session, event.token)
    }
}
