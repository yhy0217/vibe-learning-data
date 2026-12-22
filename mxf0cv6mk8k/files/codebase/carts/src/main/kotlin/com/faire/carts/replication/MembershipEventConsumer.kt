package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbMembership
import com.faire.carts.persistence.DbMembershipTable
import com.faire.common.Token
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Membership
import com.faire.retailers.MembershipEvent
import com.faire.yawn.query.YawnLockMode
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class MembershipEventConsumer @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : BatchReplicatedExposedEntityEventConsumer<DbMembership, MembershipEvent, MEMBERSHIP>() {

    override fun shouldConsume(event: MembershipEvent): Boolean {
        return super.shouldConsume(event) && (event.type == Membership.Type.SELECT && event.retailerToken != null)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<MEMBERSHIP>>,
    ): Map<Token<MEMBERSHIP>, DbMembership> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbMembershipTable) { memberships ->
                    addIn(memberships.token, chunk)
                }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
                    .list()
            }
            .associateBy { it.token }
    }

    override fun updateEntities(events: Map<Token<MEMBERSHIP>, MembershipEvent>) {
        transactor.callPrimary {
            super.updateEntities(events)

            // Since we already filtered out events without a retailer token in shouldConsume.
            val retailerTokens = events.values.mapToSet { it.retailerToken!! }
            jobPublisher.publish(BatchUpsertDbRetailerFlattenedJob(retailerTokens))
        }
    }
}
