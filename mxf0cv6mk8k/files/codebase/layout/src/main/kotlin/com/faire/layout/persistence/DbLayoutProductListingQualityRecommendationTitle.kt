package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.TitleRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_listing_quality_recommendation_titles")
internal class DbLayoutProductListingQualityRecommendationTitle : DbEntity {
    override val id: Id<DbLayoutProductListingQualityRecommendationTitle>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0L
        protected set

    @javax.persistence.Id
    @Column(name = "product_listing_quality_recommendation_token")
    lateinit var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>

    @Column(updatable = false)
    lateinit var recommendedTitle: String

    @Column
    var overrideTitle: String? = null

    @Column
    var replacedTitle: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var applicationRule: ProductListingQualityRecommendation.ApplicationRule? = null

    @Column
    @Enumerated(EnumType.STRING)
    var modelVersion: ModelVersion? = null

    private constructor(
        recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
        event: ProductListingQualityRecommendationEvent.TitleRecommendation,
    ) : super() {
        this.recommendationToken = recommendationToken
        recommendedTitle = event.recommendedTitle
        overrideTitle = event.overrideTitle
        replacedTitle = event.replacedTitle
        applicationRule = event.applicationRule
        modelVersion = event.modelVersion
    }

    fun toTitleRecommendation(): TitleRecommendation? {
        val recommended = when (applicationRule) {
            ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED -> recommendedTitle
            ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED -> overrideTitle
            ProductListingQualityRecommendation.ApplicationRule.APPLICATION_RULE_UNKNOWN,
            ProductListingQualityRecommendation.ApplicationRule.SKIP,
            ProductListingQualityRecommendation.ApplicationRule.REVERT,
            null,
            -> null
        }
        if (recommended == null || replacedTitle == null) {
            return null
        }
        return TitleRecommendation(
            recommendedTitle = recommended,
            replacedTitle = replacedTitle!!,
        )
    }

    fun sync(
        session: WriteSession,
        event: ProductListingQualityRecommendationEvent.TitleRecommendation,
    ) {
        recommendedTitle = event.recommendedTitle
        overrideTitle = event.overrideTitle
        replacedTitle = event.replacedTitle
        applicationRule = event.applicationRule
        modelVersion = event.modelVersion
    }

    internal object Factory {
        fun insert(
            session: WriteSession,
            recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
            event: ProductListingQualityRecommendationEvent.TitleRecommendation,
        ): DbLayoutProductListingQualityRecommendationTitle {
            return session.save(
                DbLayoutProductListingQualityRecommendationTitle(
                    recommendationToken = recommendationToken,
                    event = event,
                ),
            )
        }
    }
}
