package com.faire.layout.persistence

import com.faire.brand.reviews.BrandReviewSummaryEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_review_summary")
internal class DbBrandReviewSummary : DbReplicatedEntity<BrandReviewSummaryEvent> {
    @Transient
    override val id: Id<DbBrandReviewSummary> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var rating: Float = 0f

    @Column
    var reviewCount: Long = 0

    @Column(name = "review_count_by_rating")
    @SerializeAsJson
    private var _reviewCountByRating: ReviewStatistics? = null

    val reviewCountByRating: Map<Long, Long>?
        get() = _reviewCountByRating?.reviewCountByRating

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: BrandReviewSummaryEvent) {
        this.rating = event.overallRating
        this.reviewCount = event.totalReviews
        this._reviewCountByRating = event.reviewCountByRating?.let(::ReviewStatistics)
        this.sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandReviewSummaryEvent) {
        this.brandToken = event.brandToken
    }

    data class ReviewStatistics(val reviewCountByRating: Map<Long, Long>)
}
