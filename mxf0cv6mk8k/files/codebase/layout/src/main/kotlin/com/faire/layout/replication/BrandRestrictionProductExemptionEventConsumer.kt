package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandRestrictedProductExemption
import com.faire.layout.persistence.DbBrandRestrictedProductExemption.LayoutBrandRestrictedProductExemptionId
import com.faire.layout.persistence.DbBrandRestrictedProductExemptionTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.restricted_products.BrandRestrictedProductExemptionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class BrandRestrictionProductExemptionEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbBrandRestrictedProductExemption,
    BrandRestrictedProductExemptionEvent,
    LayoutBrandRestrictedProductExemptionId,
    >() {
    override fun toEntityKey(event: BrandRestrictedProductExemptionEvent): LayoutBrandRestrictedProductExemptionId {
        return LayoutBrandRestrictedProductExemptionId(event.token, event.exemptionType)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<LayoutBrandRestrictedProductExemptionId>,
    ): Map<LayoutBrandRestrictedProductExemptionId, DbBrandRestrictedProductExemption> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandRestrictedProductExemptionTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }
}
