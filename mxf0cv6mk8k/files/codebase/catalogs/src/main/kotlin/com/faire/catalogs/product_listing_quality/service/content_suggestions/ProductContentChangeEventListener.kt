package com.faire.catalogs.product_listing_quality.service.content_suggestions

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.TransactionManager
import com.faire.persistence.getNewPropertyValue
import com.faire.persistence.getOldPropertyValue
import com.faire.persistence.haveColumnsChanged
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.collection.internal.PersistentSet
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Images go through [haveImagesChanged] and lifecycleState through [hasLifecycleStateChanged]; both
 * are sub-fields that [haveColumnsChanged] can't filter on directly.
 */
private val WATCHED_SCALAR_COLUMN_NAMES: Set<String> = setOf(
    DbCatalogProduct::name.name,
    DbCatalogProduct::description.name,
)

/**
 * Hibernate listener that records [ListingQualityProductChangeEvent]s on every [DbCatalogProduct] insert
 * or update that touches `name`, `description`, `images`, or `lifecycleState`. Output is consumed by the
 * listing-quality invalidation overlay to mark active suggestions for a product as stale.
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class ProductContentChangeEventListener @Inject constructor(
    private val transactionManager: TransactionManager,
    private val recorder: ListingQualityProductChangeKinesisRecorder,
) : PostInsertEventListener, PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = requiresPostCommitHandling(persister)

    override fun requiresPostCommitHandling(persister: EntityPersister?): Boolean = false

    override fun onPostInsert(event: PostInsertEvent) {
        val dbProduct = event.entity as? DbCatalogProduct ?: return
        val session = transactionManager.getCurrent() ?: return
        recordChange(session, dbProduct, imagesChanged = true)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbProduct = event.entity as? DbCatalogProduct ?: return
        val imagesChanged = event.haveImagesChanged()
        val scalarChanged = event.haveColumnsChanged(WATCHED_SCALAR_COLUMN_NAMES)
        val lifecycleChanged = event.hasLifecycleStateChanged()
        if (!imagesChanged && !scalarChanged && !lifecycleChanged) return
        val session = transactionManager.getCurrent() ?: return
        recordChange(session, dbProduct, imagesChanged)
    }

    /** [haveColumnsChanged] is unreliable for @OneToMany — Hibernate keeps the same [PersistentSet] reference across in-place mutations. */
    private fun PostUpdateEvent.haveImagesChanged(): Boolean {
        val index = persister.propertyNames.indexOf(DbCatalogProduct::images.name)
        if (index < 0) return false

        val oldImages = oldState[index] as? PersistentSet
        val newImages = state[index] as? PersistentSet
        if (oldImages == null || newImages == null || oldImages.size != newImages.size) {
            return true
        }
        return newImages.isDirty
    }

    /** Filter on lifecycleState only — sale-state and backorder-date sub-fields of [DbCatalogProduct.states] aren't on the wire. */
    private fun PostUpdateEvent.hasLifecycleStateChanged(): Boolean {
        return getOldPropertyValue(DbCatalogProduct::states)?.lifecycleState !=
            getNewPropertyValue(DbCatalogProduct::states)?.lifecycleState
    }

    private fun recordChange(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        imagesChanged: Boolean,
    ) {
        val record = try {
            ListingQualityProductChangeEvent(
                productToken = dbProduct.token.id,
                version = dbProduct.version,
                name = dbProduct.name,
                description = dbProduct.description,
                bestImageToken = if (imagesChanged) dbProduct.getBestImage()?.token?.id else null,
                imageTokens = if (imagesChanged) {
                    dbProduct.images.sortedWith(compareBy({ it.sequence }, { it.token.id })).map { it.token.id }
                } else {
                    null
                },
                lifecycleState = dbProduct.states.lifecycleState,
                changedAt = Instant.ofEpochMilli(dbProduct.updatedAt.millis),
            )
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to project DbCatalogProduct ${dbProduct.token} to ListingQualityProductChangeEvent",
            )
            return
        }

        session.addPostCommitTask {
            try {
                recorder.addRecord(record)
            } catch (e: Exception) {
                logger.error(
                    e,
                    "Failed to buffer ListingQualityProductChangeEvent for product ${record.productToken}",
                )
            }
        }
    }
}
