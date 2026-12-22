package com.faire.layout.persistence

import com.faire.brand.reviews.BrandReviewRecommendationRequestEvent
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_REVIEW_RECOMMENDATION_REQUEST
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity
@Table(name = "brand_review_recommendation_requests")
internal class DbBrandReviewRecommendationRequest :
    DbReplicatedEntity<BrandReviewRecommendationRequestEvent>,
    DbExposedEntity<BRAND_REVIEW_RECOMMENDATION_REQUEST> {

    @Transient
    override var id: Id<DbBrandReviewRecommendationRequest> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false)
    override lateinit var token: Token<BRAND_REVIEW_RECOMMENDATION_REQUEST>

    @Column(nullable = false)
    lateinit var retailerToken: Token<RETAILER>

    @Column(nullable = false)
    lateinit var brandOrderToken: Token<BRAND_ORDER>

    @Column(nullable = false)
    @Enumerated(STRING)
    lateinit var type: ReviewRecommendationRequestType

    @Column(nullable = false)
    lateinit var sentAt: DateTime

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: BrandReviewRecommendationRequestEvent) {
        retailerToken = event.retailerToken
        brandOrderToken = event.brandOrderToken
        type = ReviewRecommendationRequestType.valueOf(event.type)
        sentAt = event.sentAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandReviewRecommendationRequestEvent) {
        token = event.token
    }
}
