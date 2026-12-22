package com.faire.carts.persistence

import com.faire.carts.BrandCartDetails
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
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
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_cart_details")
@IdClass(DbBrandCartDetails.PrimaryKey::class)
internal class DbBrandCartDetails internal constructor() : DbEntity {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandCartDetails> {
        // The actual PK in cockroach is (cart_token, brand_cart_token).
        @Column(name = "cart_token")
        private lateinit var cartToken: Token<CART>

        @Column(name = "token")
        private lateinit var brandCartToken: Token<BRAND_CART>
    }

    @Transient
    override val id: Id<DbBrandCartDetails> = Id.of(0)

    @javax.persistence.Id
    @Column(name = "cart_token", nullable = false, updatable = false)
    lateinit var cartToken: Token<CART>
        protected set

    @javax.persistence.Id
    @Column(name = "token", nullable = false, updatable = false)
    lateinit var brandCartToken: Token<BRAND_CART>
        protected set

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "contains_sale", nullable = false)
    var containsSale: Boolean = false
        protected set

    @Column(name = "currency", nullable = false)
    var currency: String = "USD"
        protected set

    @Column(name = "has_active_tiered_promo", nullable = false)
    var hasActiveTieredPromo: Boolean = false
        protected set

    @Column(name = "has_open_ended_promo", nullable = false)
    var hasOpenEndedPromo: Boolean = false
        protected set

    @Column(name = "earliest_promo_end_at", nullable = true)
    var earliestPromoEndAt: DateTime? = null
        protected set

    @Column(name = "latest_promo_end_at", nullable = true)
    var latestPromoEndAt: DateTime? = null
        protected set

    @Column(name = "latest_promo_start_at", nullable = true)
    var latestPromoStartAt: DateTime? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    lateinit var lastComputedAt: DateTime
        protected set

    internal constructor(brandCartDetails: BrandCartDetails) : this() {
        this.cartToken = brandCartDetails.cartToken
        this.brandCartToken = brandCartDetails.brandCartToken
        this.brandToken = brandCartDetails.brandToken
        update(brandCartDetails)
    }

    final fun update(brandCartDetails: BrandCartDetails) {
        check(brandCartDetails.brandCartToken == brandCartToken)
        check(brandCartDetails.cartToken == cartToken)
        check(brandCartDetails.brandToken == brandToken)
        this.containsSale = brandCartDetails.containsSale
        this.hasActiveTieredPromo = brandCartDetails.hasActiveTieredPromo
        this.hasOpenEndedPromo = brandCartDetails.hasOpenEndedPromo
        this.earliestPromoEndAt = brandCartDetails.earliestPromoEndAt
        this.latestPromoEndAt = brandCartDetails.latestPromoEndAt
        this.latestPromoStartAt = brandCartDetails.latestPromoStartAt
        this.lastComputedAt = brandCartDetails.lastComputedAt
    }

    final fun toBrandCartDetails(): BrandCartDetails {
        return BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = containsSale,
            hasActiveTieredPromo = hasActiveTieredPromo,
            hasOpenEndedPromo = hasOpenEndedPromo,
            earliestPromoEndAt = earliestPromoEndAt,
            latestPromoEndAt = latestPromoEndAt,
            latestPromoStartAt = latestPromoStartAt,
            lastComputedAt = lastComputedAt,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(session: WriteSession, brandCartDetails: BrandCartDetails): DbBrandCartDetails {
            return session.save(DbBrandCartDetails(brandCartDetails))
        }
    }
}
