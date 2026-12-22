package com.faire.catalogs.web_bridge.service

import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeRun
import com.faire.catalogs.web_bridge.service.WebBridgeElasticsearchIndexJobPublisher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.haveColumnsChanged
import com.faire.proto.web_bridge.WebBridgeRun
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val logger = Logger.getLogger(ProductArea.WEB_BRIDGE)

/**
 * Hibernate entity listener that triggers Elasticsearch index updates
 * when a [DbCatalogWebBridgeRun] status changes to COMPLETED.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeRunEntityListener @Inject constructor(
    private val esIndexJobPublisher: WebBridgeElasticsearchIndexJobPublisher,
) : PostInsertEventListener, PostUpdateEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val dbRun = (event.entity as? DbCatalogWebBridgeRun) ?: return

        if (dbRun.status == WebBridgeRun.Status.COMPLETED) {
            triggerEsIndexUpdate(
                runToken = dbRun.token.id,
                brandToken = dbRun.brandToken,
            )
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbRun = (event.entity as? DbCatalogWebBridgeRun) ?: return

        if (!event.haveColumnsChanged(setOf("status"))) {
            return
        }

        if (dbRun.status == WebBridgeRun.Status.COMPLETED) {
            triggerEsIndexUpdate(
                runToken = dbRun.token.id,
                brandToken = dbRun.brandToken,
            )
        }
    }

    private fun triggerEsIndexUpdate(
        runToken: String,
        brandToken: Token<BRAND>,
    ) {
        logger.info(
            "Web bridge run completed, triggering ES index update",
            mapOf(
                "runToken" to runToken,
                "brandToken" to brandToken.id,
            ),
        )

        esIndexJobPublisher.publish(
            brandToken = brandToken,
            pageOptionTokens = listOf(),
            updateType = UpdateType.FULL_SYNC,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
