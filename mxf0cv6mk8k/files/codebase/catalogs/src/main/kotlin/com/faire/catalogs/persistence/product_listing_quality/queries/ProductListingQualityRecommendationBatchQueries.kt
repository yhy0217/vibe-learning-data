package com.faire.catalogs.persistence.product_listing_quality.queries

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendationBatch
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH
import com.faire.persistence.EntityWithTokenQueries

object ProductListingQualityRecommendationBatchQueries :
    EntityWithTokenQueries<
        DbCatalogProductListingQualityRecommendationBatch,
        PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH,
        >(DbCatalogProductListingQualityRecommendationBatch::class.java)
