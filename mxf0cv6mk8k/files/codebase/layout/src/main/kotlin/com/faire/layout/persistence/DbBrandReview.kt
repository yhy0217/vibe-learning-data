package com.faire.layout.persistence

import com.faire.brand.reviews.BrandReviewEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_REVIEW
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_reviews")
internal class DbBrandReview : DbReplicatedEntity<BrandReviewEvent>, DbExposedEntity<BRAND_REVIEW> {
    @Transient
    override var id: Id<DbBrandReview> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false)
    override lateinit var token: Token<BRAND_REVIEW>

    @Column
    @Version
    var version: Long = 0

    @Column
    var brandOrderToken: Token<BRAND_ORDER>? = null

    @Column(nullable = false)
    var deleted: Boolean = false

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: BrandReviewEvent) {
        brandOrderToken = event.brandOrderToken
        deleted = event.deleted
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandReviewEvent) {
        token = event.token
    }
}
