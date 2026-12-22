package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.TransactionManager
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.havePropertiesChanged
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.faire.brand.sync.brandorder.RecalculateBrandFulfillmentSyncTagJob
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)

@Singleton
internal class FaireBrandShipmentFulfillmentTagEntityListener @Inject internal constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val transactionManager: TransactionManager,
    private val transactorProvider: Provider<Transactor>,
) : PostInsertEventListener, PostUpdateEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val entity = event.entity as? DbFaireBrandShipment ?: return
        scheduleTagRecalculationJobs(
            brandOrderId = entity.brandOrder.id,
            brandOrderToken = entity.brandOrder.token,
            shipmentToken = entity.token,
        )
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbFaireBrandShipment ?: return
        if (!event.havePropertiesChanged(setOf(DbFaireBrandShipment::deleted))) return
        scheduleTagRecalculationJobs(
            brandOrderId = entity.brandOrder.id,
            brandOrderToken = entity.brandOrder.token,
            shipmentToken = entity.token,
        )
    }

    private fun scheduleTagRecalculationJobs(
        brandOrderId: Id<DbFaireBrandOrder>,
        brandOrderToken: Token<BRAND_ORDER>,
        shipmentToken: Token<SHIPMENT>,
    ) {
        val session = transactionManager.joinReadOnly() ?: return
        session.addPostCommitTask {
            val jobs = transactorProvider.get().callPrimaryReadOnly { readSession ->
                readSession.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
                    val brandOrder = join(orderMatch.brand_order)
                    addEq(brandOrder.id, brandOrderId)
                }.list()
                    .map { dbOrderMatch ->
                        RecalculateBrandFulfillmentSyncTagJob(
                            identifierToken = dbOrderMatch.brand_link.token,
                            brandOrderMatchId = dbOrderMatch.id,
                        )
                    }
            }
            if (jobs.isEmpty()) {
                logger.warn(
                    message = "No brand order match found for shipment, skipping tag recalculation job",
                    metadata = mapOf(
                        "shipmentToken" to shipmentToken,
                        "brandOrderToken" to brandOrderToken,
                    ),
                )
                return@addPostCommitTask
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
