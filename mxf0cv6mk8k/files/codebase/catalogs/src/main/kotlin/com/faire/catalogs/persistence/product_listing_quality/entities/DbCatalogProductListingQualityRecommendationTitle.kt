package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent.TitleRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule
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
class DbCatalogProductListingQualityRecommendationTitle :
    DbTimestampedEntity(),
    Wireable<ProductListingQualityRecommendation.TitleRecommendation>,
    DbCatalogProductListingQualityRecommendationChildEntity<TitleRecommendation> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductListingQualityRecommendationTitle>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column(name = "product_listing_quality_recommendation_token")
    override lateinit var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>

    @Column(updatable = false)
    lateinit var recommendedTitle: String
        protected set

    @Column
    var overrideTitle: String? = null
        protected set

    @Column
    var replacedTitle: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var applicationRule: ApplicationRule? = null
        protected set

    override fun sync(event: TitleRecommendation) {
        this.recommendedTitle = event.recommendedTitle
        this.overrideTitle = event.overrideTitle
        this.replacedTitle = event.replacedTitle
        this.applicationRule = event.applicationRule
    }

    override fun toWire(wireAdapter: WireAdapter): ProductListingQualityRecommendation.TitleRecommendation {
        return ProductListingQualityRecommendation.TitleRecommendation(
            recommendedText = recommendedTitle,
            overrideText = overrideTitle,
            applicationRule = applicationRule,
        )
    }

    companion object {
        fun create(): DbCatalogProductListingQualityRecommendationTitle {
            val qualityRecommendationTitle = DbCatalogProductListingQualityRecommendationTitle()
            qualityRecommendationTitle.id = Id.generate()
            return qualityRecommendationTitle
        }
    }
}
