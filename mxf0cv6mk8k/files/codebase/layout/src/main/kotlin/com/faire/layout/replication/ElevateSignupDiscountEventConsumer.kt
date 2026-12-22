package com.faire.layout.replication

import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.direct.FaireDirectDiscountFetcher
import com.faire.layout.persistence.DbElevateSignupDiscount
import com.faire.layout.persistence.DbElevateSignupDiscount.ElevateSignupDiscountId
import com.faire.layout.persistence.DbElevateSignupDiscountTable
import com.faire.orders.events.ElevateSignupDiscountEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ElevateSignupDiscountEventConsumer @Inject constructor(
    private val faireDirectDiscountFetcher: FaireDirectDiscountFetcher,
) : BatchReplicatedEntityEventConsumer<DbElevateSignupDiscount, ElevateSignupDiscountEvent, ElevateSignupDiscountId>() {

    override fun toEntityKey(event: ElevateSignupDiscountEvent): ElevateSignupDiscountId {
        return ElevateSignupDiscountId(event.retailerToken, event.brandToken)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ElevateSignupDiscountId>,
    ): Map<ElevateSignupDiscountId, DbElevateSignupDiscount> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbElevateSignupDiscountTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }
            .associateBy { it.cid }
    }

    override fun afterCommit(events: List<ElevateSignupDiscountEvent>) {
        val retailerTokens = events.mapToSet { it.retailerToken }
        faireDirectDiscountFetcher.invalidateCache(retailerTokens)
    }
}
