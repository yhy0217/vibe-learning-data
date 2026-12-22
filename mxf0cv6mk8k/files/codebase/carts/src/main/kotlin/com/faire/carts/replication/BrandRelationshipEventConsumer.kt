package com.faire.carts.replication

import com.faire.brand.relationships.BrandRelationshipEvent
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandRelationship
import com.faire.carts.persistence.DbBrandRelationshipTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_RELATIONSHIP
import com.faire.common.mapNotNullToSet
import com.faire.core.event.RawBatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.direct.FaireDirectRelationshipFetcher
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandRelationshipEventConsumer @Inject constructor(
    private val faireDirectRelationshipFetcher: FaireDirectRelationshipFetcher,
) : RawBatchReplicatedEntityEventConsumer<
    DbBrandRelationship,
    BrandRelationshipEvent,
    Token<BRAND_RELATIONSHIP>,
    >() {
    override fun shouldConsume(event: BrandRelationshipEvent): Boolean {
        // We only care about relationships with a retailer token
        return super.shouldConsume(event) && event.retailerToken != null
    }

    override fun toEntityKey(event: BrandRelationshipEvent): Token<BRAND_RELATIONSHIP> = event.brandRelationshipToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND_RELATIONSHIP>>,
    ): Map<Token<BRAND_RELATIONSHIP>, DbBrandRelationship> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationship ->
                    addIn(brandRelationship.cid.token, chunk)
                }
                    .list()
            }
            .associateBy { it.cid.token }
    }

    override fun consumeBatch(events: List<BrandRelationshipEvent>) {
        super.consumeBatch(events)
        for (retailerToken in events.mapNotNullToSet { it.retailerToken }) {
            faireDirectRelationshipFetcher.invalidateBrandRelationshipCacheForRetailer(retailerToken)
        }
    }
}
