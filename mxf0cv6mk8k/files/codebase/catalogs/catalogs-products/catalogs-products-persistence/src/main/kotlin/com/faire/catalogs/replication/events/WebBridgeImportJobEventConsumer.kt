package com.faire.catalogs.replication.events

import com.faire.catalogs.persistence.queries.WebBridgeImportJobQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogWebBridgeImportJob
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.event.brands.web_bridge.WebBridgeImportJobEvent
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeImportJobEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogWebBridgeImportJob, WebBridgeImportJobEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: WebBridgeImportJobEvent,
    ): DbCatalogWebBridgeImportJob? {
        return WebBridgeImportJobQueries.findByTokenOrNull(session, event.token)
    }
}
