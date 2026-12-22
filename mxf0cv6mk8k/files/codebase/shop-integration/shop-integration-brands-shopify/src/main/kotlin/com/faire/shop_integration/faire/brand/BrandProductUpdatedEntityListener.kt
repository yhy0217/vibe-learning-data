package com.faire.shop_integration.faire.brand

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.haveColumnsChanged
import com.faire.proto.data.Product
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductDeletedJobHandler
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val FAIRE_BRAND_PRODUCT_WATCH_COLUMNS = setOf(DbFaireBrandProduct::lifecycle_state2.name)

/**
 * Hibernate listener that triggers a job to produce side effect caused by brand product update.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class BrandProductUpdatedEntityListener@Inject private constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {
    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbFaireBrandProduct ?: return
        if (!event.haveColumnsChanged(FAIRE_BRAND_PRODUCT_WATCH_COLUMNS)) {
            return
        }

        if (entity.lifecycle_state2 == Product.LifecycleState.SOFT_DELETED) {
            jobPublisherProvider.get().publish(
                FaireBrandProductDeletedJobHandler.Job(
                    productToken = entity.token,
                    identifierToken = entity.brand_token,
                ),
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
