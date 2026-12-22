package com.faire.layout.replication
import com.faire.brands.BrandSubdomainEvent
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandSubdomain
import com.faire.layout.persistence.DbBrandSubdomainTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandSubdomainEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandSubdomain, BrandSubdomainEvent, DbBrandSubdomain.BrandSubdomainId>() {
    override fun toEntityKey(event: BrandSubdomainEvent): DbBrandSubdomain.BrandSubdomainId {
        return DbBrandSubdomain.BrandSubdomainId(event.brandToken, event.subdomain)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<DbBrandSubdomain.BrandSubdomainId>,
    ): Map<DbBrandSubdomain.BrandSubdomainId, DbBrandSubdomain> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandSubdomainTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }
            .associateBy { it.cid }
    }
}
