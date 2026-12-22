package com.faire.shop_integration.faire.brand

import com.faire.core.jobqueue.JobPublisher
import com.faire.persistence.TransactionManager
import com.faire.persistence.Transactor
import com.faire.persistence.havePropertiesChanged
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.brandorder.RecalculateBrandFulfillmentSyncTagJob
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
internal class BrandPosOrderCancellationTagEntityListener @Inject internal constructor(
    private val transactionManager: TransactionManager,
    private val transactorProvider: Provider<Transactor>,
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {
    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbPosOrder = event.entity as? DbPosOrder ?: return
        if (!event.havePropertiesChanged(setOf(DbPosOrder::cancelledAt))) {
            return
        }
        val posOrderId = dbPosOrder.id
        val session = transactionManager.joinReadOnly() ?: return
        session.addPostCommitTask {
            transactorProvider.get().callPrimaryReadOnly { readSession ->
                val dbMatch = FaireBrandOrderMatchQueries.singleOrNullByPosOrder(readSession, readSession.load(posOrderId))
                    ?: return@callPrimaryReadOnly
                jobPublisherProvider.get().publish(
                    RecalculateBrandFulfillmentSyncTagJob(
                        identifierToken = dbMatch.brand_link.token,
                        brandOrderMatchId = dbMatch.id,
                    ),
                )
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
