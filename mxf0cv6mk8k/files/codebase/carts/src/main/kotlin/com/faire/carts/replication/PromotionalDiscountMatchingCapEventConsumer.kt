package com.faire.carts.replication

import com.faire.brand.promos.PromotionalDiscountMatchingCapEvent
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbPromotionalDiscountMatchingCap
import com.faire.carts.persistence.DbPromotionalDiscountMatchingCapTable
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.promotional_events.PromotionalEventKey
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class PromotionalDiscountMatchingCapEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbPromotionalDiscountMatchingCap,
        PromotionalDiscountMatchingCapEvent,
        PromotionalDiscountMatchingCapEventConsumer.EntityKey,
        >() {

    data class EntityKey(
        val promotionalEventType: PromotionalEventType,
        val promotionalEventKey: PromotionalEventKey?,
        val configurationType: PromotionalDiscountMatchingCap.ConfigurationType,
        val brandAudienceCriteria: AudienceCriteria?,
        val retailerAudienceCriteria: AudienceCriteria?,
    )

    override fun toEntityKey(event: PromotionalDiscountMatchingCapEvent): EntityKey {
        return EntityKey(
            event.promotionalEventType,
            event.promotionalEventKey?.let { PromotionalEventKey(it) },
            event.configurationType,
            event.brandAudienceCriteria,
            event.retailerAudienceCriteria,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EntityKey>,
    ): Map<EntityKey, DbPromotionalDiscountMatchingCap> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbPromotionalDiscountMatchingCapTable) { caps ->
                    addOr(
                        *chunk.map { key ->
                            YawnRestrictions.and(
                                YawnRestrictions.eq(caps.promotionalEventType, key.promotionalEventType),
                                YawnRestrictions.eq(caps.configurationType, key.configurationType),
                                YawnRestrictions.eqOrIsNull(caps.brandAudienceCriteria, key.brandAudienceCriteria),
                                YawnRestrictions.eqOrIsNull(caps.retailerAudienceCriteria, key.retailerAudienceCriteria),
                            )
                        }.toTypedArray(),
                    )
                }.list()
            }
            .associateBy { dbEntity ->
                EntityKey(
                    dbEntity.promotionalEventType,
                    dbEntity.promotionalEventKey,
                    dbEntity.configurationType,
                    dbEntity.brandAudienceCriteria,
                    dbEntity.retailerAudienceCriteria,
                )
            }
    }
}
