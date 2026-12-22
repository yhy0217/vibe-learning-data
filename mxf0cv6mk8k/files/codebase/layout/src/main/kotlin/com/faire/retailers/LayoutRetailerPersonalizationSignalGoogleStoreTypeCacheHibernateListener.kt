package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_STYLE_QUIZ
import com.faire.layout.persistence.DbRetailerPersonalizationSignal
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.Transactor
import com.faire.persistence.havePropertiesChanged
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostDeleteEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val TRACKED_PROPERTIES = setOf(
    DbRetailerPersonalizationSignal::googleStoreType,
    DbRetailerPersonalizationSignal::isPrimary,
)

/**
 * Layout-side analogue of the monolith's
 * [com.faire.retailers.gst_classifier.events.RetailerPersonalizationSignalGoogleStoreTypeCacheHibernateListener]:
 * invalidates [RetailerGoogleStoreTypeCache] whenever the layout service's replicated
 * `retailer_personalization_signals` row is inserted, deleted, or has its `googleStoreType`
 * or `isPrimary` column updated by the replication consumer.
 *
 * `isPrimary` is tracked because the fetcher only considers the row flagged as primary, so
 * flipping which row is primary changes the effective `googleStoreType` for the retailer even
 * when no `googleStoreType` value itself is written.
 *
 * Without this, downstream layout readers (e.g. [LayoutRetailerGoogleStoreTypeDataLoader]) keep
 * returning the cached value for up to the 1-day TTL after a retailer's store type changes in
 * the monolith and replicates over.
 *
 * Invalidation runs as a post-commit task on the active session so we do not drop the cached
 * value unless the write actually persists.
 */
@Singleton
@TagProductArea(RETAILER_STYLE_QUIZ)
@Suppress("MustHaveTypedSessionWithDbEntity")
internal class LayoutRetailerPersonalizationSignalGoogleStoreTypeCacheHibernateListener @Inject constructor(
    private val transactorProvider: Provider<Transactor>,
    private val retailerGoogleStoreTypeCacheProvider: Provider<RetailerGoogleStoreTypeCache>,
) : PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val signal = event.entity as? DbRetailerPersonalizationSignal ?: return
        scheduleInvalidate(signal.retailerToken)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val signal = event.entity as? DbRetailerPersonalizationSignal ?: return
        if (!event.havePropertiesChanged(TRACKED_PROPERTIES)) return
        scheduleInvalidate(signal.retailerToken)
    }

    override fun onPostDelete(event: PostDeleteEvent) {
        val signal = event.entity as? DbRetailerPersonalizationSignal ?: return
        scheduleInvalidate(signal.retailerToken)
    }

    private fun scheduleInvalidate(retailerToken: Token<RETAILER>) {
        val session = transactorProvider.get().joinReadOnly() ?: return
        session.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
            retailerGoogleStoreTypeCacheProvider.get().invalidateAll(listOf(retailerToken))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
