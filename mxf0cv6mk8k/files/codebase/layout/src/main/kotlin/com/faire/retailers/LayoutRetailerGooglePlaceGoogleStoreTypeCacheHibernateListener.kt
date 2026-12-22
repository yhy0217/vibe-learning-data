package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_STYLE_QUIZ
import com.faire.layout.persistence.DbRetailerGooglePlace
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
    DbRetailerGooglePlace::primaryGoogleStoreType,
    DbRetailerGooglePlace::googleStoreTypes,
)

/**
 * Layout-side mirror of the monolith's
 * [com.faire.retailers.gst_classifier.events.RetailerGooglePlaceGoogleStoreTypeCacheHibernateListener]:
 * invalidates [RetailerGoogleStoreTypeCache] on replicated `retailer_google_places` writes so layout
 * readers don't serve a stale value for up to the cache's 1-day TTL.
 */
@Singleton
@TagProductArea(RETAILER_STYLE_QUIZ)
internal class LayoutRetailerGooglePlaceGoogleStoreTypeCacheHibernateListener @Inject constructor(
    private val transactorProvider: Provider<Transactor>,
    private val retailerGoogleStoreTypeCacheProvider: Provider<RetailerGoogleStoreTypeCache>,
) : PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val place = event.entity as? DbRetailerGooglePlace ?: return
        scheduleInvalidate(place.cid.retailerToken)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val place = event.entity as? DbRetailerGooglePlace ?: return
        if (!event.havePropertiesChanged(TRACKED_PROPERTIES)) return
        scheduleInvalidate(place.cid.retailerToken)
    }

    override fun onPostDelete(event: PostDeleteEvent) {
        val place = event.entity as? DbRetailerGooglePlace ?: return
        scheduleInvalidate(place.cid.retailerToken)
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
