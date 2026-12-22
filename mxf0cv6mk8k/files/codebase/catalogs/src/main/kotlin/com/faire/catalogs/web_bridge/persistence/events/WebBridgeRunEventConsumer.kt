package com.faire.catalogs.web_bridge.persistence.events

import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeRun
import com.faire.catalogs.web_bridge.persistence.queries.WebBridgeRunQueries
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.event.brands.web_bridge.WebBridgeRunEvent
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Consumes [WebBridgeRunEvent] events to replicate web bridge run state to catalogs-web-bridge.
 *
 * This enables catalogs to react to run status changes (particularly COMPLETED status)
 * using Hibernate entity listeners to trigger Elasticsearch index updates.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeRunEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogWebBridgeRun, WebBridgeRunEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: WebBridgeRunEvent,
    ): DbCatalogWebBridgeRun? {
        return WebBridgeRunQueries.findByTokenOrNull(session, event.token)
    }
}
