package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbRetailerTable
import com.faire.carts.persistence.DbUser
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.flatMapToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.users.UserEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class UserEventConsumer @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : BatchReplicatedExposedEntityEventConsumer<DbUser, UserEvent, USER>() {

    override fun updateEntities(events: Map<Token<USER>, UserEvent>) {
        transactor.callPrimary { session ->
            super.updateEntities(events)

            val retailerTokens = findRetailerTokens(session, events.keys)
            if (retailerTokens.isNotEmpty()) {
                jobPublisher.publish(BatchUpsertDbRetailerFlattenedJob(retailerTokens))
            }
        }
    }

    private fun findRetailerTokens(session: ReadSession, userTokens: Collection<Token<USER>>): Set<Token<RETAILER>> {
        return userTokens
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMapToSet { chunk ->
                session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                    addIn(retailers.ownerUserToken, chunk)
                    project(retailers.token)
                }.set()
            }
    }
}
