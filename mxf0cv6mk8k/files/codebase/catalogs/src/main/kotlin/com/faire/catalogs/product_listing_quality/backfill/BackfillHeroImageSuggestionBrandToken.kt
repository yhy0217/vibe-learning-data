package com.faire.catalogs.product_listing_quality.backfill

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestionTable
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnBackfill
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.APPLIED
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
@NeverNotify
internal class BackfillHeroImageSuggestionBrandToken @Inject constructor() :
    YawnBackfill<DbCatalogListingQualityHeroImageSuggestion>() {

    override fun criteria(
        session: ReadSession,
    ): EntityYawnQueryBuilder<DbCatalogListingQualityHeroImageSuggestion, *> {
        return session.createYawnCriteria(DbCatalogListingQualityHeroImageSuggestionTable) { table ->
            addIn(table.state, listOf(ACTIVE, APPLIED))
            addIsNull(table.storedBrandToken)
        }
    }

    override fun backfill(
        session: WriteSession,
        entity: DbCatalogListingQualityHeroImageSuggestion,
        dryRun: Boolean,
    ) {
        val brandToken = entity.product.brandToken

        if (dryRun) {
            logger.info(
                "Dry run: would backfill brand_token",
                mapOf(
                    "suggestionId" to entity.id.id,
                    "productToken" to entity.productToken,
                    "brandToken" to brandToken,
                ),
            )
            return
        }

        entity.storedBrandToken = brandToken
        session.update(entity)
    }
}
