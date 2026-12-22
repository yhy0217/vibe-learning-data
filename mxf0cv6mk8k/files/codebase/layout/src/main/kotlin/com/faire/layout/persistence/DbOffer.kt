package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.OFFER
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Offer
import com.faire.retailers.OfferEvent
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "offers")
internal class DbOffer : DbExposedEntity<OFFER>, DbReplicatedEntity<OfferEvent>, Wireable<Offer> {
    override val id: Id<DbOffer>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column
    override lateinit var token: Token<OFFER>
        protected set

    @Column
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: Offer.State
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var offerIdentifier: String
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var name: Offer.RetailerOfferName
        protected set

    @Column
    var membershipPriceMinor: Long? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var brandDiscountType: BrandDiscount.Type? = null
        protected set

    @Column
    var discountBps: Long? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var discountLevel: Offer.DiscountBenefitLevel? = null
        protected set

    @Column
    var freeShipping: Boolean = false
        protected set

    @Column
    var recurring: Boolean = false
        protected set

    @Column
    var discountAmountMinor: Long? = null
        protected set

    @Column
    var firstOrderForBrand: Boolean = false
        protected set

    @Column
    var localCountry: Boolean = false
        protected set

    /** max applicable offer amount, no limit when null **/
    @Column
    var discountBpsCapMinor: Long? = null
        protected set

    @Column
    @SerializeAsJson
    var excludedBrands: List<String> = listOf()
        protected set

    @Column
    var currency: CurrencyUnit = CurrencyUnit.USD
        protected set

    @Column
    var appliedAt: DateTime? = null
        protected set

    @Column
    var expireAt: DateTime? = null
        protected set

    @Column
    var lastSeenAt: DateTime? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var brandCountryGroup: CountryGroup? = null
        protected set

    @Column
    var minAmountMinor: Long? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: OfferEvent) {
        retailerToken = event.retailerToken
        currency = event.currency
        state = event.state
        offerIdentifier = event.offerIdentifier
        name = event.name
        expireAt = event.expireAt
        appliedAt = event.appliedAt
        lastSeenAt = event.lastSeenAt
        brandDiscountType = event.brandDiscountType
        minAmountMinor = event.minimumAmountMinor
        firstOrderForBrand = event.firstOrderForBrand
        localCountry = event.localCountry
        discountLevel = event.discountLevel
        discountBps = event.discountBps
        discountBpsCapMinor = event.maxOfferAmountMinor
        excludedBrands = event.excludedBrands ?: listOf()
        discountAmountMinor = event.discountAmountMinor
        freeShipping = event.freeShipping
        brandCountryGroup = event.brandCountryGroup
        membershipPriceMinor = event.membershipPriceMinor
        recurring = event.recurring
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: OfferEvent) {
        this.token = event.token
    }

    fun getDiscountBenefit(): Offer.BrandDiscountBenefit? {
        if (brandDiscountType == null) {
            return null
        }
        return Offer.BrandDiscountBenefit(
            brandDiscountType = brandDiscountType!!,
            minOrderAmount = minAmountMinor?.let { moneyOf(it, currency) },
            firstOrderForBrand = firstOrderForBrand,
            localCountry = localCountry,
            discountLevel = discountLevel,
            discountBps = discountBps,
            discountBpsCapAmount = discountBpsCapMinor?.let { moneyOf(it, currency) },
            discountAmount = moneyOf(discountAmountMinor ?: 0L, currency),
            freeShipping = freeShipping,
            brandCountryGroup = brandCountryGroup,
        )
    }

    override fun toWire(wireAdapter: WireAdapter): Offer {
        return Offer(
            token = token.id,
            retailerToken = retailerToken.id,
            state = state,
            offerIdentifier = offerIdentifier,
            name = name,
            expireAt = expireAt?.millis,
            appliedAt = appliedAt?.millis,
            offerAmount = moneyOf(discountAmountMinor ?: membershipPriceMinor ?: 0L, currency),
            discountBps = discountBps,
            lastSeenAt = lastSeenAt?.millis,
            minimumAmount = moneyOf(minAmountMinor ?: 0L, currency),
            maxOfferAmount = discountBpsCapMinor?.let { moneyOf(it, currency) },
            discountBenefit = getDiscountBenefit(),
            membershipPrice = membershipPriceMinor?.let { moneyOf(it, currency) },
            recurring = recurring,
        )
    }
}
