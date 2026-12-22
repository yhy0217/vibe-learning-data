package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbElevateSignupDiscount
import com.faire.carts.persistence.DbElevateSignupDiscountTable
import com.faire.carts.persistence.ElevateSignupDiscountId
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.direct.FaireDirectDiscountFetcher
import com.faire.orders.events.ElevateSignupDiscountEvent
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ElevateSignupDiscountEventConsumer @Inject constructor(
    private val faireDirectDiscountFetcher: FaireDirectDiscountFetcher,
) : BatchReplicatedEntityEventConsumer<DbElevateSignupDiscount, ElevateSignupDiscountEvent, ElevateSignupDiscountId>() {
    override fun toEntityKey(event: ElevateSignupDiscountEvent): ElevateSignupDiscountId {
        return ElevateSignupDiscountId(event.brandToken, event.retailerToken)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ElevateSignupDiscountId>,
    ): Map<ElevateSignupDiscountId, DbElevateSignupDiscount> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbElevateSignupDiscountTable) { discounts ->
                    addOr(
                        *chunk.map { key ->
                            YawnRestrictions.and(
                                YawnRestrictions.eq(discounts.retailerToken, key.retailerToken),
                                YawnRestrictions.eq(discounts.brandToken, key.brandToken),
                            )
                        }.toTypedArray(),
                    )
                }.list()
            }
            .associateBy { dbEntity -> dbEntity.cid.copy(id = Id.of(0)) }
    }

    override fun afterCommit(events: List<ElevateSignupDiscountEvent>) {
        for (retailerToken in events.mapToSet { event -> event.retailerToken }) {
            faireDirectDiscountFetcher.invalidateCache(retailerToken)
        }
    }
}
