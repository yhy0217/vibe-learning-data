package com.faire.product

import com.faire.catalogs.products.ProductStatesMixin
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.getNewPropertyValue
import com.faire.persistence.getOldPropertyValue
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class DismissBackInStockNotificationListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {

    override fun onPostUpdate(event: PostUpdateEvent) {
        val job = when (val entity = event.entity) {
            is DbBackendProduct -> {
                val oldStates = event.getOldPropertyValue(DbBackendProduct::states)
                val newStates = event.getNewPropertyValue(DbBackendProduct::states)
                if (becameUnpurchasable(oldStates, newStates)) {
                    DismissBackInStockNotificationJob(productToken = entity.token)
                } else {
                    null
                }
            }
            is DbBackendProductOption -> {
                val oldStates = event.getOldPropertyValue(DbBackendProductOption::states)
                val newStates = event.getNewPropertyValue(DbBackendProductOption::states)
                if (becameUnpurchasable(oldStates, newStates)) {
                    DismissBackInStockNotificationJob(productToken = entity.productToken, productOptionToken = entity.token)
                } else {
                    null
                }
            }
            else -> null
        } ?: return

        jobPublisherProvider.get().publish(job)
    }

    private fun becameUnpurchasable(oldStates: ProductStatesMixin?, newStates: ProductStatesMixin?): Boolean {
        if (oldStates == null || newStates == null) {
            return false
        }
        val wentOutOfStock = oldStates.state == Product.State.FOR_SALE && newStates.state == Product.State.SALES_PAUSED
        val wasUnpublished = oldStates.lifecycleState == Product.LifecycleState.PUBLISHED &&
            newStates.lifecycleState != Product.LifecycleState.PUBLISHED
        return wentOutOfStock || wasUnpublished
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
