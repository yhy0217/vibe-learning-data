package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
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
internal class DbProductListingQualityRecommendationHeroImage : DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbProductListingQualityRecommendationHeroImage>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column(name = "product_listing_quality_recommendation_token")
    lateinit var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>

    @Column(name = "recommended_image_token")
    lateinit var recommendedImageToken: Token<IMAGE>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recommended_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    var recommendedImage: DbImage? = null

    @Column(name = "override_image_token")
    var overrideImageToken: Token<IMAGE>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "override_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    var overrideImage: DbImage? = null

    @Column(name = "replaced_image_token")
    var replacedImageToken: Token<IMAGE>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replaced_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var replacedImage: DbImage? = null

    @Column
    @Enumerated(EnumType.STRING)
    var applicationRule: ProductListingQualityRecommendation.ApplicationRule? = null

    fun sync(
        session: WriteSession,
        event: ProductListingQualityRecommendationEvent.HeroImageRecommendation,
    ) {
        recommendedImageToken = event.recommendedImageToken
        overrideImageToken = event.overrideImageToken
        replacedImageToken = event.replacedImageToken
        applicationRule = event.applicationRule
    }

    internal object Factory {
        fun insert(
            session: WriteSession,
            recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
            event: ProductListingQualityRecommendationEvent.HeroImageRecommendation,
        ): DbProductListingQualityRecommendationHeroImage {
            val dbRecommendedHeroImage = DbProductListingQualityRecommendationHeroImage()

            dbRecommendedHeroImage.id = Id.generate()
            dbRecommendedHeroImage.recommendationToken = recommendationToken
            dbRecommendedHeroImage.recommendedImageToken = event.recommendedImageToken
            dbRecommendedHeroImage.overrideImageToken = event.overrideImageToken
            dbRecommendedHeroImage.replacedImageToken = event.replacedImageToken
            dbRecommendedHeroImage.applicationRule = event.applicationRule

            session.save(dbRecommendedHeroImage)

            return dbRecommendedHeroImage
        }
    }
}
