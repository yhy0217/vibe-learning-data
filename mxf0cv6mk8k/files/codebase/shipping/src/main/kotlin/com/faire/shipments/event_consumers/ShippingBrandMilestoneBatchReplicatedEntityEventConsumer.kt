package com.faire.shipments.event_consumers

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.persistence.entities.DbShippingBrandMilestone
import com.faire.shipping.persistence.entities.DbShippingBrandMilestone.PrimaryKey
import com.faire.shipping.persistence.entities.DbShippingBrandMilestoneTable
import com.faire.users.BrandMilestoneEvent
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 250

/**
 * Replicates the monolith's `brand_milestones` rows into [DbShippingBrandMilestone], shipping's CockroachDB copy of
 * that table.
 *
 * Only the milestones in [ShippingReplicatedBrandMilestones] are stored; events for the rest are dropped, so shipping
 * holds the brand milestones it reads rather than the whole table. A row is identified by the
 * `(brand_token, brand_milestone)` pair that keys it, since [BrandMilestoneEvent] carries no token of its own.
 *
 * Writes go to the [CrdbReadWrite] [Transactor] rather than the routing [Transactor]: the entity this fills lives only
 * in shipping's CockroachDB store, while shipping still reads the monolith's MySQL database for the same data.
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandMilestoneBatchReplicatedEntityEventConsumer @Inject constructor(
    @CrdbReadWrite crdbTransactor: Transactor,
) : BatchReplicatedEntityEventConsumer<DbShippingBrandMilestone, BrandMilestoneEvent, PrimaryKey>() {

    override var transactor: Transactor = crdbTransactor

    override fun shouldConsume(event: BrandMilestoneEvent): Boolean {
        return event.brandMilestone in ShippingReplicatedBrandMilestones.MILESTONES && super.shouldConsume(event)
    }

    override fun toEntityKey(event: BrandMilestoneEvent): PrimaryKey {
        return PrimaryKey(brandToken = event.brandToken, brandMilestone = event.brandMilestone)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<PrimaryKey>,
    ): Map<PrimaryKey, DbShippingBrandMilestone> {
        return entityKeys.asSequence()
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbShippingBrandMilestoneTable) { milestone ->
                    addOr(
                        chunk.map { key ->
                            YawnRestrictions.and(
                                YawnRestrictions.eq(milestone.brandToken, key.brandToken),
                                YawnRestrictions.eq(milestone.brandMilestone, key.brandMilestone),
                            )
                        },
                    )
                }.list()
            }
            .associateBy { PrimaryKey(brandToken = it.brandToken, brandMilestone = it.brandMilestone) }
    }
}
