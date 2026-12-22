// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.purchasability

import com.faire.core.jobqueue.JobPublisher
import com.faire.product.DbBackendProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
class LogProductPurchasabilityEventListener @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : PostUpdateEventListener, PostInsertEventListener {
    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false
    override fun onPostInsert(event: PostInsertEvent) {
        val entity = event.entity
        if (entity is DbBackendProduct) {
            jobPublisher.publish(LogProductPurchasabilityJob(entity.token, entity.version))
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity
        if (entity is DbBackendProduct) {
            jobPublisher.publish(LogProductPurchasabilityJob(entity.token, entity.version))
        }
    }
}
