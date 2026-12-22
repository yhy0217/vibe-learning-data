package com.faire.catalogs.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH
import com.faire.persistence.DbEntity
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent.DescriptionRecommendation
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent.HeroImageRecommendation
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import org.joda.time.DateTime

/**
 * Mutable interface for ProductListingQualityRecommendation entities.
 * This interface provides write access to ProductListingQualityRecommendation properties.
 */
@OnlyForListingQualityMigration
interface DbMutableProductListingQualityRecommendation :
    DbProductListingQualityRecommendation {
    override var batchToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>?

    override var state: ProductListingQualityRecommendationState

    override var creationSource: ProductListingQualityRecommendationCreationSource

    override var impressionRank: Int?

    override var recommendationType: ProductListingQualityRecommendation.Type

    override var lastOverriddenAt: DateTime?

    fun markStale()

    fun removeFromBatch()

    fun clearContentOverrides()

    fun clearApplicationRule()
}

interface DbMutableProductListingQualityRecommendationChildEntity<T> : DbEntity {
    var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>
    fun sync(event: T)
}

/**
 * Mutable interface for ProductListingQualityRecommendationTitle entities.
 */
interface DbMutableProductListingQualityRecommendationTitle :
    DbProductListingQualityRecommendationTitle {
    override var overrideTitle: String?
    override var applicationRule: ProductListingQualityRecommendation.ApplicationRule?

    fun clearContentOverride()
    fun clearApplicationRule()
}

/**
 * Mutable interface for ProductListingQualityRecommendationDescription entities.
 */
interface DbMutableProductListingQualityRecommendationDescription :
    DbMutableProductListingQualityRecommendationChildEntity<DescriptionRecommendation>,
    DbProductListingQualityRecommendationDescription {
    override var overrideDescription: String?
    override var applicationRule: ProductListingQualityRecommendation.ApplicationRule?

    fun clearContentOverride()
    fun clearApplicationRule()
}

/**
 * Mutable interface for ProductListingQualityRecommendationHeroImage entities.
 */
interface DbMutableProductListingQualityRecommendationHeroImage :
    DbMutableProductListingQualityRecommendationChildEntity<HeroImageRecommendation>,
    DbProductListingQualityRecommendationHeroImage {
    override var overrideImageToken: Token<IMAGE>?
    override var applicationRule: ProductListingQualityRecommendation.ApplicationRule?
    override var replacedImageToken: Token<IMAGE>?

    fun clearContentOverride()
    fun clearApplicationRule()
}
