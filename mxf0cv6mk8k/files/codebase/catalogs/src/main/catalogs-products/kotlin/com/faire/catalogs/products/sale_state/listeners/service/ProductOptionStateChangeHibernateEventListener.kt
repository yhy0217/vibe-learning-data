package com.faire.catalogs.products.sale_state.listeners.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.sale_state.listeners.jobs.ProductOptionPurchasabilityTrackingJob
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.getNewPropertyValue
import com.faire.persistence.getOldPropertyValue
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@Singleton
internal class ProductOptionStateChangeHibernateEventListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val clock: Clock,
) : PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = requiresPostCommitHandling(persister)

    override fun requiresPostCommitHandling(persister: EntityPersister?): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbCatalogProductOption
            ?: return

        val oldState = event.getOldPropertyValue(DbCatalogProductOption::states)?.state
            ?: return
        val newState = event.getNewPropertyValue(DbCatalogProductOption::states)?.state
            ?: return

        if (oldState == newState) {
            return
        }

        val productOptionStateToPurchasabilityTransitionType = ProductOptionStateToPurchasabilityTransitionType.of(oldState, newState)
        if (productOptionStateToPurchasabilityTransitionType == ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION) {
            return
        }

        val job = ProductOptionPurchasabilityTrackingJob(
            productOptionToken = entity.token,
            stateToPurchasabilityTransitionType = productOptionStateToPurchasabilityTransitionType,
            eventDateTime = clock.currentDateTime(),
        )
        jobPublisherProvider.get().publish(job)
    }
}
