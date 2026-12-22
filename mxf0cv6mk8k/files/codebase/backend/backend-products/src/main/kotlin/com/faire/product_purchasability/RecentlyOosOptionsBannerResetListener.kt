package com.faire.product_purchasability

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.getNewPropertyValue
import com.faire.persistence.getOldPropertyValue
import com.faire.product.DbBackendProductOption
import com.faire.product_purchasability.OosToPreorderBannerResetEvaluator.shouldReset
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

/**
 * Hibernate event listener that resets the OOS to Preorder banner milestone when a product option
 * becomes unpurchasable (transitions from FOR_SALE to SALES_PAUSED).
 *
 * Event Flow:
 * 1. Catalogs service updates product option inventory/state
 * 2. ProductOptionEvent is published by catalogs
 * 3. BackendProductOptionEventConsumer receives event and updates DbBackendProductOption
 * 4. This listener detects Hibernate updates on DbBackendProductOption (despite being marked as deprecated)
 * 5. If [OosToPreorderBannerResetEvaluator] says the transition should reset the banner, publishes
 *    RecentlyOosOptionsBannerResetJob
 * 6. Job handler resets BRAND_OOS_TO_PREORDER_BANNER_DISMISSED milestone
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RecentlyOosOptionsBannerResetListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbBackendProductOption ?: return

        val oldState = event.getOldPropertyValue(DbBackendProductOption::states)?.state
        val newState = event.getNewPropertyValue(DbBackendProductOption::states)?.state

        if (!shouldReset(oldState, newState)) {
            return
        }

        jobPublisherProvider.get().publish(
            RecentlyOosOptionsBannerResetJob(
                brandToken = entity.brandToken,
            ),
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
