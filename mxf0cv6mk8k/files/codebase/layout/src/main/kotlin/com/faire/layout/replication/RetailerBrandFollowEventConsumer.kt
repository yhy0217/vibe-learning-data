package com.faire.layout.replication

import com.faire.brand.LayoutFollowedBrandsFetcher
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandFollow
import com.faire.layout.persistence.DbRetailerBrandFollow.RetailerBrandFollowsId
import com.faire.layout.persistence.DbRetailerBrandFollowTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerBrandFollowEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class RetailerBrandFollowEventConsumer @Inject constructor(
    private val followedBrandsFetcher: LayoutFollowedBrandsFetcher,
) : BatchReplicatedEntityEventConsumer<
    DbRetailerBrandFollow,
    RetailerBrandFollowEvent,
    RetailerBrandFollowsId,
    >() {
    override fun toEntityKey(event: RetailerBrandFollowEvent): RetailerBrandFollowsId {
        return RetailerBrandFollowsId(
            retailerToken = event.retailerToken,
            brandToken = event.brandToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<RetailerBrandFollowsId>,
    ): Map<RetailerBrandFollowsId, DbRetailerBrandFollow> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerBrandFollowTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }

    override fun afterCommit(events: List<RetailerBrandFollowEvent>) {
        followedBrandsFetcher.invalidateCacheForRetailers(events.map { it.retailerToken })
    }
}
