package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PROMO_CODE
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.events.PromoCodeEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.CountryGroup
import com.faire.proto.promotions.PromoCodeData
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@IdClass(DbPromoCode.PrimaryKey::class)
@Table(name = "promo_codes")
internal class DbPromoCode :
    DbTimestampedEntity(),
    DbExposedEntity<PROMO_CODE>,
    DbReplicatedEntity<PromoCodeEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbPromoCode> {
        @Column(name = "token")
        private lateinit var token: Token<PROMO_CODE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PROMO_CODE>
        protected set

    @Transient
    override val id: Id<DbPromoCode> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var code: String
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: PromoCodeData.Type
        protected set

    @Column(nullable = false)
    lateinit var startedAt: DateTime
        protected set

    @Column
    var expiredAt: DateTime? = null
        protected set

    @Column
    var minimumOrderAmountCents: Long? = null
        protected set

    @Column
    var singleUse: Boolean? = null
        protected set

    @Column
    var brandToken: Token<BRAND>? = null
        protected set

    @Column
    var discountPercentage: Long? = null
        protected set

    @Column
    var isFreeShipping: Boolean? = null
        protected set

    @Column
    var currency: CurrencyUnit? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var cancellationState: PromoCodeEvent.CancellationState? = null
        protected set

    @Column
    var lastReactivatedAt: DateTime? = null
        protected set

    @Column
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var ruleType: PromoCodeData.RuleType? = null
        protected set

    @Column(nullable = false)
    var isOpeningOrderOnly: Boolean = false
        protected set

    @Column(nullable = false)
    var excludesFaireDirectOrders: Boolean = false
        protected set

    @Column(nullable = false)
    var onlyFaireDirectOrders: Boolean = false
        protected set

    @Column(nullable = false)
    var newBrandsOnly: Boolean = false
        protected set

    @Column(nullable = false)
    var newRetailersOnly: Boolean = false
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var country: Country? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var countryGroup: CountryGroup? = null
        protected set

    @Column
    var deprecated: Boolean? = null
        protected set

    @Column
    var discountAmountMinor: Long? = null
        protected set

    @Column
    var discountPercentageCapMinor: Long? = null
        protected set

    override fun initialize(session: WriteSession, event: PromoCodeEvent) = Unit

    override fun sync(event: PromoCodeEvent) {
        token = event.token
        code = event.code
        type = event.type
        startedAt = event.startedAt
        expiredAt = event.expiredAt
        minimumOrderAmountCents = event.minimumOrderAmountCents
        singleUse = event.singleUse
        brandToken = event.brandToken
        discountPercentage = event.discountPercentage
        isFreeShipping = event.isFreeShipping
        currency = event.currency
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        cancellationState = event.cancellationState
        lastReactivatedAt = event.lastReactivatedAt
        retailerToken = event.retailerToken
        ruleType = event.ruleType
        isOpeningOrderOnly = event.isOpeningOrderOnly
        excludesFaireDirectOrders = event.excludesFaireDirectOrders
        onlyFaireDirectOrders = event.onlyFaireDirectOrders
        newBrandsOnly = event.newBrandsOnly
        newRetailersOnly = event.newRetailersOnly
        country = event.country
        countryGroup = event.countryGroup
        deprecated = event.deprecated
        discountAmountMinor = event.discountAmountMinor
        discountPercentageCapMinor = event.discountPercentageCapMinor
    }
}
