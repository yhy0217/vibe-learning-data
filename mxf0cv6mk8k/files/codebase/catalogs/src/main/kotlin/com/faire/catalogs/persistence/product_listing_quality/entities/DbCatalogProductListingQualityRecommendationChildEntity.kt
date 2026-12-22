package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.persistence.DbEntity

internal interface DbCatalogProductListingQualityRecommendationChildEntity<T> : DbEntity {
    var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>
    fun sync(event: T)
}
