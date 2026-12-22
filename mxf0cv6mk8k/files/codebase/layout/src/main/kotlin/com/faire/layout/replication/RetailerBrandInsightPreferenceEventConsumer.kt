package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandInsightPreference
import com.faire.layout.persistence.DbRetailerBrandInsightPreference.RetailerBrandInsightPreferenceId
import com.faire.layout.persistence.DbRetailerBrandInsightPreferenceTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerBrandInsightPreferenceEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerBrandInsightPreferenceEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbRetailerBrandInsightPreference,
        RetailerBrandInsightPreferenceEvent,
        RetailerBrandInsightPreferenceId,
        >() {
    override fun toEntityKey(
        event: RetailerBrandInsightPreferenceEvent,
    ): RetailerBrandInsightPreferenceId {
        return RetailerBrandInsightPreferenceId(
            retailerToken = event.retailerToken,
            brandToken = event.brandToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<RetailerBrandInsightPreferenceId>,
    ): Map<RetailerBrandInsightPreferenceId, DbRetailerBrandInsightPreference> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerBrandInsightPreferenceTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }
}
