package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandOrder
import com.faire.carts.persistence.DbBrandOrderTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.RefreshOrderedBrandsJobHandler.Companion.RefreshOrderedBrandsJob
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val JOB_BATCH_PUBLISH_SIZE = 100

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandOrderEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) :
    BatchReplicatedEntityEventConsumer<DbBrandOrder, BrandOrderEvent, Token<BRAND_ORDER>>() {
    override fun toEntityKey(event: BrandOrderEvent): Token<BRAND_ORDER> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND_ORDER>>,
    ): Map<Token<BRAND_ORDER>, DbBrandOrder> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
                    addIn(brandOrder.cid.token, chunk)
                }
                    .list()
            }
            .associateBy { it.cid.token }
    }

    override fun updateEntities(events: Map<Token<BRAND_ORDER>, BrandOrderEvent>) {
        super.updateEntities(events)

        val retailerOrderedBrandUpdateJobs = events.values.mapToSet { RefreshOrderedBrandsJob(it.retailerToken) }
        for (jobBatch in retailerOrderedBrandUpdateJobs.chunked(JOB_BATCH_PUBLISH_SIZE)) {
            jobPublisher.publishInBatch(jobBatch)
        }
    }
}
