package com.faire.catalogs.persistence.product_listing_quality.events

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.common.toToken
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CatalogsListingQualityHeroImageSuggestionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogListingQualityHeroImageSuggestion,
        ListingQualityHeroImageSuggestionEvent,
        ListingQualityHeroImageSuggestionQueries.EntityKey,
        >() {
    override fun toEntityKey(
        event: ListingQualityHeroImageSuggestionEvent,
    ): ListingQualityHeroImageSuggestionQueries.EntityKey {
        return ListingQualityHeroImageSuggestionQueries.EntityKey(
            event.productToken,
            event.suggestedImage.token!!.toToken(),
            event.currentImageToken!!,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ListingQualityHeroImageSuggestionQueries.EntityKey>,
    ): Map<ListingQualityHeroImageSuggestionQueries.EntityKey, DbCatalogListingQualityHeroImageSuggestion> {
        return entityKeys.chunked(100)
            .flatMap { chunk ->
                ListingQualityHeroImageSuggestionQueries.getAllByEntityKeys(
                    session,
                    chunk,
                )
            }
            .associateBy { suggestion ->
                ListingQualityHeroImageSuggestionQueries.EntityKey(
                    suggestion.productToken,
                    suggestion.suggestedImageToken,
                    suggestion.currentImageToken,
                )
            }
    }
}
