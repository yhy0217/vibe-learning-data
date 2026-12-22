package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbListingQualityBrandFeatureExclusion
import com.faire.layout.persistence.DbListingQualityBrandFeatureExclusion.BrandFeatureExclusionKey
import com.faire.layout.persistence.DbListingQualityBrandFeatureExclusionTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ListingQualityBrandFeatureExclusionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ListingQualityBrandFeatureExclusionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbListingQualityBrandFeatureExclusion,
        ListingQualityBrandFeatureExclusionEvent,
        BrandFeatureExclusionKey,
        >() {
    override fun toEntityKey(event: ListingQualityBrandFeatureExclusionEvent): BrandFeatureExclusionKey {
        return BrandFeatureExclusionKey(
            brandToken = event.brandToken,
            featureType = event.featureType,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<BrandFeatureExclusionKey>,
    ): Map<BrandFeatureExclusionKey, DbListingQualityBrandFeatureExclusion> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbListingQualityBrandFeatureExclusionTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }
}
