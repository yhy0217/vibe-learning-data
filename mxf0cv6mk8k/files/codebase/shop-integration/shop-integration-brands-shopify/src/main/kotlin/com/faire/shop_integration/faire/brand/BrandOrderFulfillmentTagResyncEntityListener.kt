package com.faire.shop_integration.faire.brand

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TransactionManager
import com.faire.persistence.Transactor
import com.faire.persistence.getOldPropertyValue
import com.faire.shop_integration.converters.toFulfillmentTag
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.brandorder.BrandOrderFulfillmentTagResyncer
import com.faire.shop_integration.faire.brand.sync.brandorder.ResyncBrandOrderFulfillmentTagJob
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

/**
 * Publishes [ResyncBrandOrderFulfillmentTagJob] when a brand order's `fulfilledBy` has its fulfillment tag changed.
 * The job will update the corresponding matched Shopify (POS) order's fulfillment tag accordingly.
 */
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
internal class BrandOrderFulfillmentTagResyncEntityListener @Inject internal constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val transactionManager: TransactionManager,
    private val transactorProvider: Provider<Transactor>,
    private val resyncerProvider: Provider<BrandOrderFulfillmentTagResyncer>,
) : PostUpdateEventListener {

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbFaireBrandOrder ?: return
        val oldTag = event.getOldPropertyValue(DbFaireBrandOrder::fulfilledBy).toFulfillmentTag()
        if (oldTag == entity.fulfilledBy.toFulfillmentTag()) return
        val session = transactionManager.joinReadOnly() ?: return

        val brandOrderId = entity.id
        val brandToken = entity.brand_token
        session.addPostCommitTask {
            if (!resyncerProvider.get().isRolledOutFor(brandToken)) return@addPostCommitTask
            val jobs = transactorProvider.get().callPrimaryReadOnly { readSession ->
                FaireBrandOrderMatchQueries.findLinkedToPosOrderByBrandOrderId(readSession, brandOrderId)
                    .filter { dbOrderMatch -> dbOrderMatch.brand_link.isActive() }
                    .map { dbOrderMatch ->
                        ResyncBrandOrderFulfillmentTagJob(
                            identifierToken = dbOrderMatch.brand_link.token,
                            brandOrderMatchId = dbOrderMatch.id,
                            brandToken = brandToken,
                        )
                    }
            }
            val publisher = jobPublisherProvider.get()
            for (job in jobs) {
                publisher.publish(job)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
