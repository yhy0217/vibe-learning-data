package com.faire.catalogs.web_bridge.service

import com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItem
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.catalogs.web_bridge.service.WebBridgeElasticsearchIndexJobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.haveColumnsChanged
import com.faire.proto.web_bridge.WebBridgeImportJob
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val logger = Logger.getLogger(ProductArea.WEB_BRIDGE)

/**
 * Hibernate entity listener that triggers Elasticsearch DELETE jobs
 * when a [DbCatalogWebBridgeImportJobItem] status changes to COMPLETED.
 *
 * When a product is successfully imported, it should be removed from the
 * web bridge products ES index since it's no longer available for import.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeImportJobItemEntityListener @Inject constructor(
    private val esIndexJobPublisher: WebBridgeElasticsearchIndexJobPublisher,
) : PostUpdateEventListener {

    override fun onPostUpdate(event: PostUpdateEvent) {
        val item = (event.entity as? DbCatalogWebBridgeImportJobItem) ?: return
        if (!event.haveColumnsChanged(setOf("status"))) return
        if (item.status != WebBridgeImportJob.Status.COMPLETED) return

        val brandToken = item.importJob?.brandToken ?: run {
            logger.warn(
                "Cannot determine brandToken for import job item, skipping ES delete. " +
                    "Import job may not have replicated yet.",
                mapOf(
                    "importJobItemToken" to item.token.id,
                    "importJobToken" to item.importJobToken.id,
                ),
            )
            return
        }

        logger.info(
            "Import job item completed, triggering ES index delete",
            mapOf(
                "importJobItemToken" to item.token.id,
                "sourceItemId" to item.sourceItemId,
                "brandToken" to brandToken.id,
            ),
        )

        esIndexJobPublisher.publish(
            brandToken = brandToken,
            pageOptionTokens = listOf(item.sourceItemId),
            updateType = UpdateType.DELETE,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
