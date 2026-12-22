package com.faire.layout.persistence

import com.faire.brand.reviews.BrandReviewRecommendationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_review_recommendations")
internal class DbBrandReviewRecommendation : DbEntity, DbReplicatedEntity<BrandReviewRecommendationEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbBrandReviewRecommendation>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(nullable = false)
    lateinit var retailerToken: Token<RETAILER>

    @Column(nullable = false)
    lateinit var brandOrderToken: Token<BRAND_ORDER>

    @Column
    var deletedAt: DateTime? = null
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: BrandReviewRecommendationEvent) {
        retailerToken = event.retailerToken
        brandOrderToken = event.brandOrderToken
        deletedAt = event.deletedAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandReviewRecommendationEvent) {
        id = Id.generate()
    }
}
