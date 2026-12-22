package com.faire.catalogs.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH
import com.faire.core.cache.Wireable
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.Id
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import org.joda.time.DateTime

/**
 * Read-only interface for ProductListingQualityRecommendation entities.
 * If you need write access, please use DbMutableProductListingQualityRecommendation.
 */
@OnlyForListingQualityMigration
interface DbProductListingQualityRecommendation :
    DbEntity,
    DbExposedEntity<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    Wireable<ProductListingQualityRecommendation> {

    override val id: Id<out DbProductListingQualityRecommendation>

    override val token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>

    val createdAt: DateTime

    val updatedAt: DateTime

    val product: DbCatalogsListingQualityMigratingProductReference?

    val productToken: Token<PRODUCT>

    val brandToken: Token<BRAND>

    val batchToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>?

    val state: ProductListingQualityRecommendationState

    val creationSource: ProductListingQualityRecommendationCreationSource

    val reviewRequired: Boolean

    val impressionRank: Int?

    val titleRecommendation: DbProductListingQualityRecommendationTitle?

    val descriptionRecommendation: DbProductListingQualityRecommendationDescription?

    val heroImageRecommendation: DbProductListingQualityRecommendationHeroImage?

    val recommendationType: ProductListingQualityRecommendation.Type

    val lastOverriddenAt: DateTime?

    fun getReplacedTitle(): String?

    fun getReplacedDescription(): String?

    fun getReplacedHeroImage(): Image?
}

/**
 * Read-only interface for ProductListingQualityRecommendationTitle entities.
 */
interface DbProductListingQualityRecommendationTitle : DbEntity {
    override val id: Id<out DbProductListingQualityRecommendationTitle>
    val recommendedTitle: String
    val overrideTitle: String?
    val replacedTitle: String?
    val applicationRule: ProductListingQualityRecommendation.ApplicationRule?
    val modelVersion: ProductListingQualityRecommendation.TitleRecommendation.ModelVersion?
}

/**
 * Read-only interface for ProductListingQualityRecommendationDescription entities.
 */
interface DbProductListingQualityRecommendationDescription : DbEntity {
    override val id: Id<out DbProductListingQualityRecommendationDescription>
    val recommendedDescription: String
    val overrideDescription: String?
    val replacedDescription: String?
    val applicationRule: ProductListingQualityRecommendation.ApplicationRule?

    fun getNonNullReplacedDescription(): String
}

/**
 * Read-only interface for ProductListingQualityRecommendationHeroImage entities.
 */
interface DbProductListingQualityRecommendationHeroImage : DbEntity {
    override val id: Id<out DbProductListingQualityRecommendationHeroImage>
    val recommendedImageToken: Token<IMAGE>
    val overrideImageToken: Token<IMAGE>?
    val replacedImageToken: Token<IMAGE>?
    val applicationRule: ProductListingQualityRecommendation.ApplicationRule?
    val modelVersion: ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion?
    val recommendedImage: DbImageEntity
    val overrideImage: DbImageEntity?
    val replacedImage: DbImageEntity?
}
