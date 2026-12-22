package com.faire.layout.replication

import com.faire.brand.relationships.BrandRelationshipEvent
import com.faire.core.event.BackfillChunkSplitPolicy
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.event.DefaultBackfillChunkSplitPolicy
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandRelationship
import com.faire.layout.persistence.DbBrandRelationship.BrandRelationshipId
import com.faire.layout.persistence.DbBrandRelationshipTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandRelationship.Reason.ELEVATE
import com.faire.retailers.RetailerZipCodeProtector
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@DefaultBackfillChunkSplitPolicy(
    BackfillChunkSplitPolicy.DO_NOT_SPLIT,
    reason = "toEntityKey (retailerToken, brandToken, reason) is coarser than event shardingKey",
)
internal class BrandRelationshipEventConsumer @Inject constructor(
    private val zipCodeProtector: RetailerZipCodeProtector,
) : BatchReplicatedEntityEventConsumer<DbBrandRelationship, BrandRelationshipEvent, BrandRelationshipId>() {
    override fun toEntityKey(event: BrandRelationshipEvent): BrandRelationshipId {
        return BrandRelationshipId(event.retailerToken!!, event.brandToken, event.reason)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<BrandRelationshipId>,
    ): Map<BrandRelationshipId, DbBrandRelationship> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandRelationshipTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }
            .associateBy { it.cid }
    }

    override fun shouldConsume(event: BrandRelationshipEvent): Boolean {
        return super.shouldConsume(event) && event.retailerToken != null
    }

    override fun afterCommit(events: List<BrandRelationshipEvent>) {
        val retailerTokens = events
            .filter { it.reason == ELEVATE }
            .mapNotNull { it.retailerToken }
        zipCodeProtector.invalidateCachesForRetailers(retailerTokens.toSet())
    }
}
