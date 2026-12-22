package com.faire.layout.replication

import com.faire.brand.BrandProductCountEvent
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandProductCount
import com.faire.layout.persistence.DbBrandProductCountTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class BrandProductCountEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbBrandProductCount,
    BrandProductCountEvent,
    DbBrandProductCount.BrandProductCountId,
    >() {

    override fun toEntityKey(event: BrandProductCountEvent): DbBrandProductCount.BrandProductCountId {
        return DbBrandProductCount.getBrandProductCountId(event)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<DbBrandProductCount.BrandProductCountId>,
    ): Map<DbBrandProductCount.BrandProductCountId, DbBrandProductCount> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandProductCountTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }
            .associateBy { it.cid }
    }
}
