package com.faire.shop_integration.faire.brand

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.havePropertiesChanged
import com.faire.shop_integration.faire.brand.product_match.TriggerBrandProductMatchingJob
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
@Suppress("MustHaveTypedSessionWithDbEntity")
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class FaireBrandProductOptionSkuChangedEntityListener @Inject internal constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostInsertEventListener, PostUpdateEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val dbProductOption = event.entity as? DbFaireBrandProductOption ?: return
        if (dbProductOption.sku == null) return
        publishTrigger(dbProductOption)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbProductOption = event.entity as? DbFaireBrandProductOption ?: return
        if (!event.havePropertiesChanged(setOf(DbFaireBrandProductOption::sku))) return
        publishTrigger(dbProductOption)
    }

    private fun publishTrigger(dbProductOption: DbFaireBrandProductOption) {
        jobPublisherProvider.get().publish(
            TriggerBrandProductMatchingJob(brandToken = dbProductOption.product.brand_token),
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
