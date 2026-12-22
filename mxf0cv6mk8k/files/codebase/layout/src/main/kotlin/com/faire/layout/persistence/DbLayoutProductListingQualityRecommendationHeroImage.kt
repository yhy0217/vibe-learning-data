package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.HeroImageRecommendation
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
internal class DbLayoutProductListingQualityRecommendationHeroImage : DbEntity {
    override val id: Id<DbLayoutProductListingQualityRecommendationHeroImage>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0L
        protected set

    @javax.persistence.Id
    @Column(name = "product_listing_quality_recommendation_token")
    lateinit var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>

    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(name = "recommended_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    @ManyToOne(fetch = FetchType.EAGER)
    lateinit var recommendedImage: DbLayoutImage

    @Column(name = "recommended_image_token")
    lateinit var recommendedImageToken: Token<IMAGE>

    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(name = "override_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    @ManyToOne(fetch = FetchType.EAGER)
    var overrideImage: DbLayoutImage? = null

    @Column(name = "override_image_token")
    var overrideImageToken: Token<IMAGE>? = null

    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(name = "replaced_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    @ManyToOne(fetch = FetchType.EAGER)
    var replacedImage: DbLayoutImage? = null

    @Column(name = "replaced_image_token")
    var replacedImageToken: Token<IMAGE>? = null

    @Column
    @Enumerated(EnumType.STRING)
    var applicationRule: ProductListingQualityRecommendation.ApplicationRule? = null

    private constructor(
        session: WriteSession,
        recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
        event: ProductListingQualityRecommendationEvent.HeroImageRecommendation,
    ) : super() {
        this.recommendationToken = recommendationToken
        sync(session, event)
    }

    fun toHeroImageRecommendation(): HeroImageRecommendation? {
        val recommended = when (applicationRule) {
            ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED -> recommendedImage
            ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED -> overrideImage
            ProductListingQualityRecommendation.ApplicationRule.APPLICATION_RULE_UNKNOWN,
            ProductListingQualityRecommendation.ApplicationRule.SKIP,
            ProductListingQualityRecommendation.ApplicationRule.REVERT,
            null,
            -> null
        }

        if (recommended == null || replacedImage == null) {
            return null
        }

        return HeroImageRecommendation(
            recommendedImage = recommended.toWire(),
            replacedImage = replacedImage!!.toWire(),
        )
    }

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
        ): DbLayoutProductListingQualityRecommendationHeroImage {
            return session.save(
                DbLayoutProductListingQualityRecommendationHeroImage(
                    session = session,
                    recommendationToken = recommendationToken,
                    event = event,
                ),
            )
        }
    }
}
