package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object CatalogsListingQualityEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogProductListingQualityRecommendation::class,
        DbCatalogProductListingQualityRecommendationBatch::class,
        DbCatalogProductListingQualityRecommendationTitle::class,
        DbCatalogProductListingQualityRecommendationDescription::class,
        DbCatalogProductListingQualityRecommendationHeroImage::class,
        DbCatalogListingQualityBrandFeatureExclusions::class,
        DbCatalogsListingQualityProductOptionReference::class,
        DbCatalogsListingQualityProductReference::class,
        DbListingQualityImageReference::class,
        DbCatalogListingQualityHeroImageSuggestion::class,
        DbCatalogProductListingQualityIssue::class,
        DbCatalogProductListingQualityMetrics::class,

        DbListingQualityCategoryTreeNodeProductReference::class,
        DbListingQualityCategoryTreeNodeReference::class,
    )
}
