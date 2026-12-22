package com.faire.shipping.fulfillment.persistence.cache

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.HibernateModule
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.TransactionManager
import com.faire.persistence.havePropertiesChanged
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.proto.FulfillmentVendor
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.EventType
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostDeleteEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

/**
 * Invalidates [FbfBrandReplicationCache] after commit whenever a brand's linked fulfillment
 * credentials are inserted, deleted, or have their `unlinkedAt` timestamp changed.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class FbfBrandReplicationCacheHibernateListener @Inject internal constructor(
    private val transactionManager: TransactionManager,
    private val cacheProvider: Provider<FbfBrandReplicationCache>,
) : PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {
    override fun onPostInsert(event: PostInsertEvent) {
        val entity = event.entity as? DbFulfillmentCredentials ?: return
        if (entity.fulfillmentVendor == FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN) return

        enqueueCacheInvalidation(entity.brandToken)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbFulfillmentCredentials ?: return
        if (entity.fulfillmentVendor == FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN) return
        if (!event.havePropertiesChanged(setOf(DbFulfillmentCredentials::unlinkedAt))) return

        enqueueCacheInvalidation(entity.brandToken)
    }

    override fun onPostDelete(event: PostDeleteEvent) {
        val entity = event.entity as? DbFulfillmentCredentials ?: return
        if (entity.fulfillmentVendor == FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN) return

        enqueueCacheInvalidation(entity.brandToken)
    }

    private fun enqueueCacheInvalidation(brandToken: Token<BRAND>) {
        checkNotNull(transactionManager.joinReadOnly()) {
            "Hibernate listener is impossible outside of transaction"
        }.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
            cacheProvider.get().invalidate(brandToken)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}

internal object FbfBrandReplicationCacheHibernateModule : HibernateModule() {
    override fun configureHibernate() {
        bindListener<FbfBrandReplicationCacheHibernateListener>(
            EventType.POST_INSERT,
            EventType.POST_UPDATE,
            EventType.POST_DELETE,
        )
    }
}
