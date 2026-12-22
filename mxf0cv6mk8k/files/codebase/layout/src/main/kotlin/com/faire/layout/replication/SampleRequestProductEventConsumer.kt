package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbSampleRequestProduct
import com.faire.layout.persistence.DbSampleRequestProduct.SampleRequestProductId
import com.faire.layout.persistence.DbSampleRequestProductTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.samples.SampleRequestProductEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class SampleRequestProductEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbSampleRequestProduct, SampleRequestProductEvent, SampleRequestProductId>() {
    override fun toEntityKey(event: SampleRequestProductEvent): SampleRequestProductId {
        return SampleRequestProductId(
            sampleRequestToken = event.sampleRequestToken,
            productToken = event.productToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<SampleRequestProductId>,
    ): Map<SampleRequestProductId, DbSampleRequestProduct> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbSampleRequestProductTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }
            .associateBy { it.cid }
    }
}
