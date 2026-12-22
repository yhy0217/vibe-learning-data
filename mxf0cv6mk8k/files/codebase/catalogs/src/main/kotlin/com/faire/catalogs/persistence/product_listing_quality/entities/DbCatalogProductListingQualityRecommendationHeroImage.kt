package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent.HeroImageRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_listing_quality_recommendation_hero_images")
class DbCatalogProductListingQualityRecommendationHeroImage :
    DbTimestampedEntity(),
    Wireable<ProductListingQualityRecommendation.HeroImageRecommendation>,
    DbCatalogProductListingQualityRecommendationChildEntity<HeroImageRecommendation> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductListingQualityRecommendationHeroImage>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column(name = "product_listing_quality_recommendation_token")
    override lateinit var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>

    @JoinColumn(name = "recommended_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    @ManyToOne(fetch = FetchType.EAGER, targetEntity = DbListingQualityImageReference::class)
    @NotFound(action = NotFoundAction.IGNORE)
    lateinit var recommendedImage: DbListingQualityImageReference

    @Column(name = "recommended_image_token")
    lateinit var recommendedImageToken: Token<IMAGE>
        protected set

    @JoinColumn(name = "override_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    @ManyToOne(fetch = FetchType.EAGER)
    @NotFound(action = NotFoundAction.IGNORE)
    var overrideImage: DbListingQualityImageReference? = null

    @Column(name = "override_image_token")
    var overrideImageToken: Token<IMAGE>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var applicationRule: ApplicationRule? = null
        protected set

    @JoinColumn(name = "replaced_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    @ManyToOne(fetch = FetchType.EAGER)
    @NotFound(action = NotFoundAction.IGNORE)
    var replacedImage: DbListingQualityImageReference? = null

    @Column(name = "replaced_image_token")
    var replacedImageToken: Token<IMAGE>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var modelVersion: ModelVersion
        protected set

    override fun sync(event: HeroImageRecommendation) {
        this.recommendedImageToken = event.recommendedImageToken
        this.overrideImageToken = event.overrideImageToken
        this.replacedImageToken = event.replacedImageToken
        this.applicationRule = event.applicationRule
        // modelVersion shouldn't be null, only null situation is that the event is coming from an old deployment
        this.modelVersion = event.modelVersion ?: ModelVersion.MODEL_VERSION_UNKNOWN
    }

    override fun toWire(wireAdapter: WireAdapter): ProductListingQualityRecommendation.HeroImageRecommendation {
        // recommendedImage is a lateinit @ManyToOne with @NotFound(IGNORE); it can be unset when the
        // related image row is missing or when the entity was just persisted in the same session.
        val recommendedImage = if (::recommendedImage.isInitialized) recommendedImage else null
        return ProductListingQualityRecommendation.HeroImageRecommendation(
            recommendedImage = recommendedImage?.let { wireAdapter.toWire(it) },
            overrideImage = overrideImage?.let { wireAdapter.toWire(it) },
            applicationRule = applicationRule,
        )
    }

    companion object {
        fun create(): DbCatalogProductListingQualityRecommendationHeroImage {
            val qualityRecommendationHeroImage = DbCatalogProductListingQualityRecommendationHeroImage()
            qualityRecommendationHeroImage.id = Id.generate()
            return qualityRecommendationHeroImage
        }

        fun create(
            session: WriteSession,
            dbRecommendation: DbCatalogProductListingQualityRecommendation,
            recommendedImageToken: Token<IMAGE>,
            replacedImageToken: Token<IMAGE>,
            modelVersion: ModelVersion,
        ): DbCatalogProductListingQualityRecommendationHeroImage {
            return DbCatalogProductListingQualityRecommendationHeroImage().apply {
                this.id = Id.generate()
                this.recommendationToken = dbRecommendation.token
                this.recommendedImageToken = recommendedImageToken
                this.replacedImageToken = replacedImageToken
                this.replacedImage = replacedImage
                this.modelVersion = modelVersion
                session.save(this)
            }
        }
    }
}
