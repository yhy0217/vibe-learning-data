package com.faire.layout.replication

import com.faire.catalogs.videos.ProductVideoEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_VIDEO
import com.faire.common.mapNotNullToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductVideo
import com.faire.layout.product.ProductTileVideoFetcher
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductVideoEventConsumer @Inject constructor(
    private val productTileVideoFetcher: ProductTileVideoFetcher,
) : BatchReplicatedExposedEntityEventConsumer<DbProductVideo, ProductVideoEvent, PRODUCT_VIDEO>() {

    /**
     * A product video is uploaded before it is associated with a product, so the monolith publishes events with no
     * [ProductVideoEvent.productToken]. The replica is only read by product, so those rows are of no use here.
     */
    override fun shouldConsume(event: ProductVideoEvent): Boolean {
        return event.productToken != null && super.shouldConsume(event)
    }

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbProductVideo?,
        event: ProductVideoEvent,
    ): DbProductVideo? {
        if (dbExistingEntity == null) {
            return super.createOrUpdateExistingIfRelevant(session, dbExistingEntity, event)
        }

        if (event.version < dbExistingEntity.sourceVersion) {
            return null
        }

        if (!dbExistingEntity.hasRelevantChanges(event)) {
            return null
        }

        return doCreateOrUpdateEntity(session, dbExistingEntity, event)
    }

    /**
     * Invalidates after the replica is written so a reload cannot observe the pre-event rows. Invalidation is keyed by
     * product rather than by video because that is how the tile-video cache is keyed.
     */
    override fun updateEntities(events: Map<Token<PRODUCT_VIDEO>, ProductVideoEvent>) {
        super.updateEntities(events)

        productTileVideoFetcher.invalidate(events.values.mapNotNullToSet { it.productToken })
    }
}
