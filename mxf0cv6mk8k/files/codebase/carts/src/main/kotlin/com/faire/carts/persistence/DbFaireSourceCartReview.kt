package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.FAIRE_SOURCE_CART_REVIEW
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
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
@Table(name = "faire_source_cart_reviews")
@IdClass(DbFaireSourceCartReview.PrimaryKey::class)
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class DbFaireSourceCartReview : DbTimestampedEntity() {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbFaireSourceCartReview> {
        @Column(name = "token")
        private lateinit var token: Token<FAIRE_SOURCE_CART_REVIEW>
    }

    @Transient
    override val id: Id<DbFaireSourceCartReview> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var token: Token<FAIRE_SOURCE_CART_REVIEW>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "cart_token", updatable = false)
    lateinit var cartToken: Token<CART>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_token", insertable = false, updatable = false)
    lateinit var cart: DbCart
        protected set

    @Column(name = "user_token", updatable = false)
    lateinit var userToken: Token<USER>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_token", insertable = false, updatable = false)
    lateinit var user: DbUser
        protected set

    @Column(nullable = true)
    var cancelledAt: DateTime? = null

    @Enumerated(EnumType.STRING)
    @Column(nullable = true)
    var cancellationReason: FaireSourceCartReviewCancellationReason? = null

    internal object Factory {
        fun create(
            session: WriteSession,
            dbUser: DbUser,
            dbCart: DbCart,
        ): DbFaireSourceCartReview {
            return session.save(
                DbFaireSourceCartReview().apply {
                    this.userToken = dbUser.token
                    this.user = dbUser
                    this.cartToken = dbCart.token
                    this.cart = dbCart
                    this.token = Token.generate()
                },
            )
        }
    }
}

enum class FaireSourceCartReviewCancellationReason {
    FAIRE_SOURCE_SAVED_FOR_LATER,
    ACCOUNT_USER_DEACTIVATED,
    FAIRE_SOURCE_CART_CHECKED_OUT,
}
