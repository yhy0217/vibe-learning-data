package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.DescriptionRecommendation
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_listing_quality_recommendation_descriptions")
internal class DbProductListingQualityRecommendationDescription : DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbProductListingQualityRecommendationDescription>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column(name = "product_listing_quality_recommendation_token")
    lateinit var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>

    @Column(updatable = false)
    lateinit var recommendedDescription: String

    @Column
    var overrideDescription: String? = null

    @Column
    var replacedDescription: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var applicationRule: ProductListingQualityRecommendation.ApplicationRule? = null

    fun toDescriptionRecommendation(): DescriptionRecommendation? {
        val recommended = when (applicationRule) {
            ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED -> recommendedDescription
            ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED -> overrideDescription
            ProductListingQualityRecommendation.ApplicationRule.APPLICATION_RULE_UNKNOWN,
            ProductListingQualityRecommendation.ApplicationRule.SKIP,
            ProductListingQualityRecommendation.ApplicationRule.REVERT,
            null,
            -> null
        }
        return if (recommended == null || replacedDescription == null) {
            null
        } else {
            DescriptionRecommendation(
                recommendedDescription = recommended,
                replacedDescription = replacedDescription!!,
            )
        }
    }

    fun sync(
        session: WriteSession,
        event: ProductListingQualityRecommendationEvent.DescriptionRecommendation,
    ) {
        recommendedDescription = event.recommendedDescription
        overrideDescription = event.overrideDescription
        replacedDescription = event.replacedDescription
        applicationRule = event.applicationRule
    }

    internal object Factory {
        fun insert(
            session: WriteSession,
            recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
            event: ProductListingQualityRecommendationEvent.DescriptionRecommendation,
        ): DbProductListingQualityRecommendationDescription {
            val dbRecommendationDescription = DbProductListingQualityRecommendationDescription()

            dbRecommendationDescription.id = Id.generate()
            dbRecommendationDescription.recommendationToken = recommendationToken
            dbRecommendationDescription.recommendedDescription = event.recommendedDescription
            dbRecommendationDescription.overrideDescription = event.overrideDescription
            dbRecommendationDescription.replacedDescription = event.replacedDescription
            dbRecommendationDescription.applicationRule = event.applicationRule

            session.save(dbRecommendationDescription)

            return dbRecommendationDescription
        }
    }
}
