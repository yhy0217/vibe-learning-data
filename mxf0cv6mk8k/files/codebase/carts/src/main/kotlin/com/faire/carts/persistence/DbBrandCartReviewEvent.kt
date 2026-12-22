package com.faire.carts.persistence

import com.faire.carts.BrandCartReviewCancellationReason
import com.faire.carts.BrandCartReviewEventType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_CART_REVIEW_EVENT
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_cart_review_events")
@IdClass(DbBrandCartReviewEvent.PrimaryKey::class)
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class DbBrandCartReviewEvent : DbEntity {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandCartReviewEvent> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_CART_REVIEW_EVENT>
    }

    @Transient
    override val id: Id<DbBrandCartReviewEvent> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var token: Token<BRAND_CART_REVIEW_EVENT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var sourceVersion: Long = 0

    @Column(updatable = false)
    var createdAt: DateTime? = null

    @Column(updatable = false)
    var updatedAt: DateTime? = null

    @Column(name = "brand_cart_token", updatable = false)
    lateinit var brandCartToken: Token<BRAND_CART>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var brandCart: DbBrandCart
        protected set

    @Column(name = "user_token", updatable = false)
    lateinit var userToken: Token<USER>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var user: DbUser
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: BrandCartReviewEventType
        protected set

    @Column(nullable = true)
    var cancelledAt: DateTime? = null

    @Enumerated(EnumType.STRING)
    @Column(nullable = true)
    var cancellationReason: BrandCartReviewCancellationReason? = null

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            dbUser: DbUser,
            dbBrandCart: DbBrandCart,
            type: BrandCartReviewEventType,
        ): DbBrandCartReviewEvent {
            val dbBrandCartReviewEvent = DbBrandCartReviewEvent().apply {
                this.userToken = dbUser.token
                this.user = dbUser
                this.brandCartToken = dbBrandCart.token
                this.brandCart = dbBrandCart
                this.type = type
                this.token = Token.generate()
                this.createdAt = clock.currentDateTime()
                this.updatedAt = clock.currentDateTime()
            }

            session.save(dbBrandCartReviewEvent)
            return dbBrandCartReviewEvent
        }
    }
}
