package com.faire.catalogs.product_listing_quality.backfill

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendationDescription
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendationDescriptionTable
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Backfills [DbCatalogProductListingQualityRecommendationDescription.localeKey] to en_US for legacy
 * description recommendation rows created before the locale was recorded (locale_key is null).
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@NotifyAfter("2026-09-27")
internal class BackfillDescriptionRecommendationLocaleKey @Inject internal constructor() :
    YawnBackfill<DbCatalogProductListingQualityRecommendationDescription>() {

    override fun backfill(
        session: WriteSession,
        entity: DbCatalogProductListingQualityRecommendationDescription,
        dryRun: Boolean,
    ) {
        // The criteria only selects null rows, but guard in case the row changed between selection and load.
        if (entity.localeKey != null) return

        if (dryRun) {
            logger.info("Dry run: would set localeKey=en_US for description recommendation ${entity.id}")
            return
        }

        entity.backfillLocaleKey(LocaleKey.ENGLISH)
        session.update(entity)
    }

    override fun criteria(
        session: ReadSession,
    ): EntityYawnQueryBuilder<DbCatalogProductListingQualityRecommendationDescription, *> {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationDescriptionTable) { description ->
            addIsNull(description.localeKey)
        }
    }
}
