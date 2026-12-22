package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.localization.LocaleKey
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent.DescriptionRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.REVERT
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
class DbCatalogProductListingQualityRecommendationDescription :
    DbTimestampedEntity(),
    Wireable<ProductListingQualityRecommendation.DescriptionRecommendation>,
    DbCatalogProductListingQualityRecommendationChildEntity<DescriptionRecommendation> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductListingQualityRecommendationDescription>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column(name = "product_listing_quality_recommendation_token")
    override lateinit var recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>

    @Column(updatable = false)
    lateinit var recommendedDescription: String
        protected set

    // TODO(brock.jenken): Set back to updatable once backfill is run
    @Column
    var localeKey: LocaleKey? = null
        protected set

    @Column
    var overrideDescription: String? = null
        protected set

    @Column
    var replacedDescription: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var applicationRule: ApplicationRule? = null
        protected set

    /**
     * Populates [localeKey] for legacy rows created before the locale was recorded. [localeKey] is
     * otherwise write-once (set at creation in [create]); this exists solely for one-time backfills.
     *
     * TODO(brock.jenken): Remove once backfill is run
     */
    fun backfillLocaleKey(localeKey: LocaleKey) {
        this.localeKey = localeKey
    }

    fun applyRecommended() {
        this.overrideDescription = null
        this.applicationRule = APPLY_RECOMMENDED
    }

    fun applyReverted() {
        this.overrideDescription = null
        this.applicationRule = REVERT
    }

    fun applyEdited(overrideDescription: String?) {
        this.overrideDescription = overrideDescription
        this.applicationRule = APPLY_EDITED
    }

    override fun sync(event: DescriptionRecommendation) {
        this.recommendedDescription = event.recommendedDescription
        val eventLocaleKey = event.localeKey
        if (eventLocaleKey != null) {
            this.localeKey = LocaleKey.parse(eventLocaleKey)
        }
        this.overrideDescription = event.overrideDescription
        this.replacedDescription = event.replacedDescription
        this.applicationRule = event.applicationRule
    }

    override fun toWire(wireAdapter: WireAdapter): ProductListingQualityRecommendation.DescriptionRecommendation {
        return ProductListingQualityRecommendation.DescriptionRecommendation(
            recommendedText = recommendedDescription,
            overrideText = overrideDescription,
            replacedText = replacedDescription,
            applicationRule = applicationRule,
        )
    }

    companion object {
        fun create(): DbCatalogProductListingQualityRecommendationDescription {
            val qualityRecommendationDescription = DbCatalogProductListingQualityRecommendationDescription()
            qualityRecommendationDescription.id = Id.generate()
            return qualityRecommendationDescription
        }

        fun create(
            session: WriteSession,
            dbRecommendation: DbCatalogProductListingQualityRecommendation,
            recommendedDescription: String,
            replacedDescription: String?,
            localeKey: LocaleKey?,
        ): DbCatalogProductListingQualityRecommendationDescription {
            return DbCatalogProductListingQualityRecommendationDescription().apply {
                this.id = Id.generate()
                this.recommendationToken = dbRecommendation.token
                this.recommendedDescription = recommendedDescription
                this.localeKey = localeKey
                this.replacedDescription = replacedDescription
                session.save(this)
            }
        }
    }
}
