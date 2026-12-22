package com.faire.layout.replication

import com.faire.address.Country
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbShippingRegion
import com.faire.layout.persistence.DbShippingRegionTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.shipments.ShippingRegionEvent
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingRegionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbShippingRegion,
        ShippingRegionEvent,
        ShippingRegionEventConsumer.EntityKey,
        >() {

    data class EntityKey(
        val country: Country,
        val stateOrProvince: StateOrProvince?,
    )

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EntityKey>,
    ): Map<EntityKey, DbShippingRegion> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbShippingRegionTable) { regions ->
                    addOr(
                        *chunk.map { key ->
                            YawnRestrictions.and(
                                YawnRestrictions.eq(regions.country, key.country),
                                YawnRestrictions.eqOrIsNull(regions.stateOrProvince, key.stateOrProvince),
                            )
                        }.toTypedArray(),
                    )
                }.list()
            }
            .associateBy { dbEntity ->
                EntityKey(
                    dbEntity.country,
                    dbEntity.stateOrProvince,
                )
            }
    }

    override fun toEntityKey(event: ShippingRegionEvent): EntityKey {
        return EntityKey(
            event.country,
            event.stateOrProvince,
        )
    }
}
