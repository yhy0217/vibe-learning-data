package com.faire.layout.persistence

import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.LAYOUT_BRAND_REVIEW_BANNER_RECOMMENDATION_REQUEST
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity
@Table(name = "layout_brand_review_banner_recommendation_requests")
@Immutable
internal class DbLayoutBrandReviewBannerRecommendationRequest :
    DbExposedEntity<LAYOUT_BRAND_REVIEW_BANNER_RECOMMENDATION_REQUEST> {

    @get:Transient
    override val id: Id<DbLayoutBrandReviewBannerRecommendationRequest>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false)
    override lateinit var token: Token<LAYOUT_BRAND_REVIEW_BANNER_RECOMMENDATION_REQUEST>
        protected set

    @Column(nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(nullable = false)
    lateinit var brandOrderToken: Token<BRAND_ORDER>
        protected set

    @Column(nullable = false)
    @Enumerated(STRING)
    lateinit var type: ReviewRecommendationRequestType
        protected set

    @Column(nullable = false)
    lateinit var sentAt: DateTime
        protected set

    private constructor(
        retailerToken: Token<RETAILER>,
        brandOrderToken: Token<BRAND_ORDER>,
        type: ReviewRecommendationRequestType,
        sentAt: DateTime,
    ) : super() {
        token = Token.generate()
        this.retailerToken = retailerToken
        this.brandOrderToken = brandOrderToken
        this.type = type
        this.sentAt = sentAt
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            retailerToken: Token<RETAILER>,
            brandOrderToken: Token<BRAND_ORDER>,
            type: ReviewRecommendationRequestType,
            sentAt: DateTime,
        ): DbLayoutBrandReviewBannerRecommendationRequest {
            return session.save(
                DbLayoutBrandReviewBannerRecommendationRequest(
                    retailerToken = retailerToken,
                    brandOrderToken = brandOrderToken,
                    type = type,
                    sentAt = sentAt,
                ),
            )
        }
    }
}
