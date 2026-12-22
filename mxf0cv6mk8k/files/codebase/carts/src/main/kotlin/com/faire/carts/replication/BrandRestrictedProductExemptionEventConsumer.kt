package com.faire.carts.replication

import com.faire.carts.persistence.BrandRestrictedProductExemptionId
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandRestrictedProductExemption
import com.faire.carts.persistence.DbBrandRestrictedProductExemptionTable
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.restricted_products.BrandRestrictedProductExemptionEvent
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandRestrictedProductExemptionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBrandRestrictedProductExemption,
        BrandRestrictedProductExemptionEvent,
        BrandRestrictedProductExemptionId,
        >() {

    override fun toEntityKey(event: BrandRestrictedProductExemptionEvent): BrandRestrictedProductExemptionId {
        return BrandRestrictedProductExemptionId(event.token, event.exemptionType)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<BrandRestrictedProductExemptionId>,
    ): Map<BrandRestrictedProductExemptionId, DbBrandRestrictedProductExemption> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandRestrictedProductExemptionTable) { exemptions ->
                    addOr(
                        *chunk.map { key ->
                            and(
                                eq(exemptions.cid.brandToken, key.brandToken),
                                eq(exemptions.cid.exemptionType, key.exemptionType),
                            )
                        }.toTypedArray(),
                    )
                }.list()
            }
            .associateBy { dbEntity -> dbEntity.cid.copy(id = Id.of(0)) }
    }
}
