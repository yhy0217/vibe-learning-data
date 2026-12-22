package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.money.moneyOf
import com.faire.orders.events.ElevateSignupDiscountEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireDirectDiscount
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class ElevateSignupDiscountId(
    @Column(name = "brand_token", updatable = false, nullable = false)
    var brandToken: Token<BRAND>,

    @Column(name = "retailer_token", updatable = false, nullable = false)
    var retailerToken: Token<RETAILER>,

    @Transient
    override val id: Id<DbElevateSignupDiscount> = Id.of(0),
) : CompositeId<DbElevateSignupDiscount>

@YawnEntity
@Entity
@Table(name = "elevate_signup_discounts")
internal class DbElevateSignupDiscount :
    DbReplicatedEntity<ElevateSignupDiscountEvent>,
    DbCompositeKeyEntity<ElevateSignupDiscountId, DbElevateSignupDiscount> {
    @EmbeddedId
    override lateinit var cid: ElevateSignupDiscountId
        protected set

    @Column
    @Version
    protected var version: Long = 0

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    var brand: DbBrand? = null
        protected set

    @Column(name = "brand_token", updatable = false, insertable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "retailer_token", updatable = false, insertable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(name = "amount_cents")
    var amountCents: Long = 0
        protected set

    @Column
    lateinit var currency: CurrencyUnit
        protected set

    @Column(name = "free_shipping_until")
    var freeShippingUntil: DateTime? = null
        protected set

    @Column(name = "num_days_extended")
    var numDaysExtended: Long = 0
        protected set

    @Column(name = "expires_at")
    var expiresAt: DateTime? = null
        protected set

    @Column(name = "claimed_at")
    var claimedAt: DateTime? = null

    @Column(nullable = false)
    var amountBps: Long = 0

    @Column
    var maxAmountCents: Long? = null

    override fun sync(event: ElevateSignupDiscountEvent) {
        cid = ElevateSignupDiscountId(event.brandToken, event.retailerToken)
        brandToken = event.brandToken
        retailerToken = event.retailerToken
        amountCents = event.amountCents
        currency = CurrencyUnit.of(event.currency)
        freeShippingUntil = event.freeShippingUntil
        numDaysExtended = event.numDaysExtended
        expiresAt = event.expiresAt
        claimedAt = event.claimedAt
        amountBps = event.amountBps
        maxAmountCents = event.maxAmountCents
    }

    override fun initialize(session: WriteSession, event: ElevateSignupDiscountEvent) = Unit

    fun toFaireDirectDiscount(): FaireDirectDiscount {
        return FaireDirectDiscount(
            brandToken = brandToken.id,
            retailerToken = retailerToken.id,
            bonusAmount = moneyOf(amountCents, currency),
            amountCents = amountCents,
            freeShippingUntilDate = freeShippingUntil?.millis,
            creditExpiresAtDate = expiresAt?.millis,
            creditClaimedAtDate = claimedAt?.millis,
            numDaysExtended = numDaysExtended,
            amountBps = amountBps,
            maxAmount = maxAmountCents?.let { moneyOf(it, currency) },
        )
    }
}
