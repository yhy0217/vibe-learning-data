package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART_REQUESTED_REVIEWER
import com.faire.common.TokenType.BRAND_CART_REVIEW_EVENT
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_cart_requested_reviewers")
@IdClass(DbBrandCartRequestedReviewer.PrimaryKey::class)
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class DbBrandCartRequestedReviewer : DbEntity {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandCartRequestedReviewer> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_CART_REQUESTED_REVIEWER>
    }

    @Transient
    override val id: Id<DbBrandCartRequestedReviewer> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var token: Token<BRAND_CART_REQUESTED_REVIEWER>
        protected set

    @Column(name = "review_event_token", updatable = false, nullable = false)
    lateinit var reviewEventToken: Token<BRAND_CART_REVIEW_EVENT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false, nullable = false)
    lateinit var reviewEvent: DbBrandCartReviewEvent
        protected set

    @Column(name = "requested_from_token", updatable = false, nullable = false)
    lateinit var requestedFromToken: Token<USER>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false, nullable = false)
    lateinit var requestedFrom: DbUser
        protected set

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            reviewEventToken: Token<BRAND_CART_REVIEW_EVENT>,
            reviewRequestedFromToken: Token<USER>,
        ): DbBrandCartRequestedReviewer {
            val dbBrandCartRequestedReviewer = DbBrandCartRequestedReviewer().apply {
                this.reviewEventToken = reviewEventToken
                this.requestedFromToken = reviewRequestedFromToken
                this.token = Token.generate()
            }

            return session.save(dbBrandCartRequestedReviewer)
        }
    }
}
