package com.faire.catalogs.web_bridge.service

import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeSkippedProduct
import com.faire.catalogs.web_bridge.service.WebBridgeElasticsearchIndexJobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.persister.entity.EntityPersister

private val logger = Logger.getLogger(ProductArea.WEB_BRIDGE)

/**
 * Hibernate entity listener that triggers Elasticsearch DELETE jobs
 * when a [DbCatalogWebBridgeSkippedProduct] is created.
 *
 * When a product is skipped by a brand, it should be removed from the
 * web bridge products ES index since it's no longer available for import.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeSkippedProductEntityListener @Inject constructor(
    private val esIndexJobPublisher: WebBridgeElasticsearchIndexJobPublisher,
) : PostInsertEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val skippedProduct = (event.entity as? DbCatalogWebBridgeSkippedProduct) ?: return

        val pageOptionToken = skippedProduct.pageOptionToken

        logger.info(
            "Skipped product replicated, triggering ES index mark as skipped",
            mapOf(
                "skippedProductId" to skippedProduct.id.longValue().toString(),
                "pageOptionToken" to pageOptionToken,
                "brandToken" to skippedProduct.brandToken.id,
            ),
        )

        esIndexJobPublisher.publish(
            brandToken = skippedProduct.brandToken,
            pageOptionTokens = listOf(pageOptionToken),
            updateType = UpdateType.MARK_SKIPPED,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
