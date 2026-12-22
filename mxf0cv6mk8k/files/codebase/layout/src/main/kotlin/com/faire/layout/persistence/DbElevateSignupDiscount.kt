package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.money.moneyOf
import com.faire.layout.persistence.DbElevateSignupDiscount.ElevateSignupDiscountId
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
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "elevate_signup_discounts")
internal class DbElevateSignupDiscount :
    DbReplicatedEntity<ElevateSignupDiscountEvent>,
    DbCompositeKeyEntity<ElevateSignupDiscountId, DbElevateSignupDiscount> {
    @Embeddable
    data class ElevateSignupDiscountId(
        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<BRAND>,
    ) : CompositeId<DbElevateSignupDiscount> {
        override val id: Id<DbElevateSignupDiscount>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: ElevateSignupDiscountId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @NotFound(action = NotFoundAction.IGNORE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    var brand: DbBrand? = null
        protected set

    @Column
    var amountCents: Long = 0
        protected set

    @Column
    lateinit var currency: CurrencyUnit
        protected set

    @Column
    var freeShippingUntil: DateTime? = null
        protected set

    @Column
    var numDaysExtended: Long = 0
        protected set

    @Column
    var expiresAt: DateTime? = null
        protected set

    @Column
    var claimedAt: DateTime? = null

    @Column(nullable = false)
    var amountBps: Long = 0

    @Column
    var maxAmountCents: Long? = null

    override fun sync(event: ElevateSignupDiscountEvent) {
        sourceVersion = event.version
        amountCents = event.amountCents
        currency = CurrencyUnit.of(event.currency)
        freeShippingUntil = event.freeShippingUntil
        numDaysExtended = event.numDaysExtended
        expiresAt = event.expiresAt
        claimedAt = event.claimedAt
        amountBps = event.amountBps
        maxAmountCents = event.maxAmountCents
    }

    override fun initialize(session: WriteSession, event: ElevateSignupDiscountEvent) {
        this.cid = ElevateSignupDiscountId(event.retailerToken, event.brandToken)
    }

    fun toFaireDirectDiscount(): FaireDirectDiscount {
        return FaireDirectDiscount(
            brandToken = cid.brandToken.id,
            retailerToken = cid.retailerToken.id,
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
