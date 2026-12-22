package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbRetailer
import com.faire.carts.persistence.DbRetailerTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.Env
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerEvent
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.yawn.query.YawnLockMode
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class RetailerEventConsumer @Inject constructor(
    private val insiderEligibilityServiceDataLoader: CoreInsiderEligibilityService.DataLoader,
    private val jobPublisher: JobPublisher,
    private val env: Env,
) : BatchReplicatedEntityEventConsumer<DbRetailer, RetailerEvent, Token<RETAILER>>() {
    override fun toEntityKey(event: RetailerEvent): Token<RETAILER> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<RETAILER>>,
    ): Map<Token<RETAILER>, DbRetailer> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerTable) { retailers ->
                    addIn(retailers.token, chunk)
                }
                    .setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
                    .list()
            }
            .associateBy { dbEntity -> dbEntity.token }
    }

    override fun updateEntities(events: Map<Token<RETAILER>, RetailerEvent>) {
        transactor.callPrimary {
            super.updateEntities(events)

            // Store flattened version of retailer, once the replicated retailers have been committed.
            jobPublisher.publish(BatchUpsertDbRetailerFlattenedJob(events.keys))

            // Invalidate the membership eligibility cache for any potentially affected retailers.
            insiderEligibilityServiceDataLoader.invalidateCaches(events.keys)

            if (env.isSandbox) {
                // In sandbox environment, we are using an in-memory version of CRDB, which seems to have issues with
                // PESSIMISTIC_WRITE locking. As a workaround, we are going to manually update membership eligibility for the
                // affected retailers in the cache during event replication.
                for (event in events) {
                    insiderEligibilityServiceDataLoader.loadMembershipEligibilityForRetailer(event.key)
                }
            }
        }
    }

    companion object {
        internal val MAX_BATCH_SIZE = 20
    }
}
