package com.faire.shop_integration.faire.brand

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.TransactionManager
import com.faire.persistence.Transactor
import com.faire.persistence.castAs
import com.faire.persistence.havePropertiesChanged
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.brandorder.RecalculateBrandFulfillmentSyncTagJob
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
@Singleton
internal class BrandOrderFulfillmentSyncStatusEntityListener @Inject internal constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val transactionManager: TransactionManager,
    private val transactorProvider: Provider<Transactor>,
) : PostInsertEventListener, PostUpdateEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val entity = event.entity as? DbBrandOrderFulfillmentSyncStatus ?: return
        publishJob(entity.id.castAs<DbFaireBrandOrderMatch>())
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbBrandOrderFulfillmentSyncStatus ?: return
        if (!event.havePropertiesChanged(
                setOf(
                    DbBrandOrderFulfillmentSyncStatus::fulfillmentSyncStatus,
                    DbBrandOrderFulfillmentSyncStatus::fulfillmentSyncSkipReason,
                ),
            )
        ) {
            return
        }
        publishJob(entity.id.castAs<DbFaireBrandOrderMatch>())
    }

    private fun publishJob(brandOrderMatchId: Id<DbFaireBrandOrderMatch>) {
        val session = transactionManager.joinReadOnly() ?: return
        session.addPostCommitTask {
            transactorProvider.get().callPrimaryReadOnly { readSession ->
                val dbOrderMatch = FaireBrandOrderMatchQueries.findByIdOrNull(readSession, brandOrderMatchId)
                    ?: return@callPrimaryReadOnly
                jobPublisherProvider.get().publish(
                    RecalculateBrandFulfillmentSyncTagJob(
                        identifierToken = dbOrderMatch.brand_link.token,
                        brandOrderMatchId = brandOrderMatchId,
                    ),
                )
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
