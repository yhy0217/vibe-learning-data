package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.address.LegacyStateOrProvince
import com.faire.address.abbreviation
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toDateTimeZone
import com.faire.common.toToken
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.Address
import com.faire.proto.data.Membership
import com.faire.proto.data.RetailerOrderMinimumOverride
import com.faire.proto.data.StateOrProvince
import com.faire.proto.idv.BusinessIdentifier.IdentifierState
import com.faire.retailers.RetailerEvent
import com.faire.retailers.insider.MembershipEligibility
import com.faire.retailers.insider.MembershipEligibility.NOT_ELIGIBLE
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction.IGNORE
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import java.io.Serializable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@IdClass(DbRetailer.PrimaryKey::class)
@Table(name = "retailers")
@BatchSize(size = 100)
internal class DbRetailer :
    DbEntity,
    DbExposedEntity<RETAILER>,
    DbReplicatedEntity<RetailerEvent>,
    Serializable {
    // This is a workaround so we can make `token` the primary key
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbRetailer> {
        @Column(name = "token")
        private lateinit var token: Token<RETAILER>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbRetailer> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var name: String

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var country: Country

    @Column
    @Enumerated(EnumType.STRING)
    var stateOrProvince: LegacyStateOrProvince? = null

    @Column
    @Enumerated(EnumType.STRING)
    var shippingCountry: Country? = null

    @Column
    @Enumerated(EnumType.STRING)
    var shippingStateOrProvince: StateOrProvince? = null

    @Column
    var shippingPostalCode: String? = null

    @Column
    var shippingCity: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var addressCountry: Country? = null

    @Column
    @Enumerated(EnumType.STRING)
    var addressStateOrProvince: StateOrProvince? = null

    @Column
    var timeZone: DateTimeZone? = null
        protected set

    @Column
    @RecomputeCartItemIssuesOnUpdate
    lateinit var currencyUnit: CurrencyUnit

    @Column
    var firstOrderAt: DateTime? = null

    @Column
    var lastOrderAt: DateTime? = null

    @Column
    var firstOrderFreeShippingEnabled: Boolean? = false

    @Column
    var employeeGrantedFreeShippingEndAt: DateTime? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "best_location_token")
    var bestLocation: DbAddress? = null
        protected set

    @BatchSize(size = 100)
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "retailer_token")
    var businessIdentifiers: MutableList<DbRetailerBusinessIdentifier> = mutableListOf()

    @Column
    @Enumerated(value = EnumType.STRING)
    var insiderExperimentState: LegacyStateOrProvince? = null

    @BatchSize(size = 100)
    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "order_minimum_overrides",
        joinColumns = [JoinColumn(name = "retailer_token")],
        inverseJoinColumns = [JoinColumn(name = "brand_token")],
    )
    val orderMinimumOverrideBrands = mutableSetOf<DbBrand>()

    @Column
    lateinit var createdAt: DateTime

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_user_token", insertable = false, updatable = false)
    @NotFound(action = IGNORE)
    var ownerUser: DbUser? = null

    @Column(name = "owner_user_token")
    var ownerUserToken: Token<USER>? = null

    @BatchSize(size = 100)
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "retailer_token")
    val insiderMemberships = mutableListOf<DbMembership>()

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var socialSeller: Boolean = false

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var onlineOnly: Boolean = false

    @Column
    var cartToken: Token<CART>? = null

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var identityConfirmed: Boolean = false

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var membershipEligibility = NOT_ELIGIBLE

    @Column
    var blacklisted: Boolean = false

    @Column
    var bankrupted: Boolean = false

    @Column
    var isReseller: Boolean? = null

    @Column
    var addressToken: Token<ADDRESS>? = null

    @Column
    var bestAddressPostalCode: String? = null
        protected set

    @Column
    var bestAddressH3Index: FaireEncodedH3Index? = null
        protected set

    fun isBlacklistedOrBankrupted(): Boolean {
        return blacklisted || bankrupted
    }

    override fun sync(event: RetailerEvent) {
        token = event.token
        name = event.name
        createdAt = event.createdAt
        country = event.country
        stateOrProvince = event.bestAddressState
        shippingCountry = event.shippingCountry
        shippingStateOrProvince = event.shippingStateOrProvince
        shippingCity = event.shippingCity
        shippingPostalCode = event.shippingPostalCode
        addressCountry = event.addressCountry
        addressStateOrProvince = event.addressStateOrProvince
        timeZone = event.timeZone?.toDateTimeZone()
        currencyUnit = CurrencyUnit.of(event.currency)
        firstOrderAt = event.firstOrderAt
        lastOrderAt = event.lastOrderAt
        employeeGrantedFreeShippingEndAt = event.employeeGrantedFreeShippingEndAt
        insiderExperimentState = event.insiderExperimentState
        firstOrderFreeShippingEnabled = event.firstOrderFreeShippingEnabled
        ownerUserToken = event.ownerTokens.firstOrNull()
        onlineOnly = event.isOnlineOnly
        socialSeller = event.isSocialSeller
        isReseller = event.isReseller
        cartToken = event.cartToken
        identityConfirmed = event.identityConfirmed
        membershipEligibility = event.membershipEligibility?.let { MembershipEligibility.valueOf(it) } ?: NOT_ELIGIBLE
        blacklisted = event.blacklisted
        bankrupted = event.bankrupted
        addressToken = event.address?.token?.toToken()
        bestAddressH3Index = event.bestAddressH3Index?.let { FaireEncodedH3Index(it) }
        bestAddressPostalCode = event.bestAddressPostalCode
    }

    override fun syncChildEntities(session: WriteSession, event: RetailerEvent) {
        syncBusinessIdentifiers(session, event)
        syncOverrides(session, event)
        syncBestLocation(session, event.bestLocation)
    }

    override fun initialize(session: WriteSession, event: RetailerEvent) = Unit

    private fun syncBusinessIdentifiers(session: WriteSession, event: RetailerEvent) {
        session.hibernateSession()
            .createNativeQuery("DELETE FROM retailer_business_identifiers WHERE retailer_token = :retailer_token")
            .setParameter("retailer_token", event.token.id)
            .executeUpdate()
        session.flush()
        businessIdentifiers.clear()
        val defaultStoreBusinessIdentifiers = event.businessIdentifiers?.filter { businessIdentifier ->
            businessIdentifier.isForDefaultStore == true && businessIdentifier.state != IdentifierState.DELETED
        }
        businessIdentifiers.addAll(
            (defaultStoreBusinessIdentifiers ?: listOf()).map { businessIdentifierEvent ->
                DbRetailerBusinessIdentifier.Factory.insert(session, event.token, businessIdentifierEvent)
            },
        )
    }

    private fun syncOverrides(session: WriteSession, event: RetailerEvent) {
        session.hibernateSession()
            .createNativeQuery("DELETE FROM order_minimum_overrides WHERE retailer_token = :retailer_token")
            .setParameter("retailer_token", event.token.id)
            .executeUpdate()
        session.flush()
        (event.orderMinimumOverrideBrandTokens ?: listOf()).map { brandToken ->
            DbOrderMinimumOverride.Factory.create(session, brandToken, event.token)
        }
    }

    private fun syncBestLocation(session: WriteSession, newAddress: Address?) {
        bestLocation = if (newAddress != null) {
            DbAddress.Factory.getOrCreate(session, newAddress)
        } else {
            null
        }
    }

    fun toCartRetailer(): CartRetailer {
        return CartRetailer(
            token = token,
            name = name,
            createdAt = createdAt,
            country = country,
            stateOrProvince = stateOrProvince,
            ownerUserToken = ownerUserToken,
            shippingCountry = shippingCountry,
            shippingStateOrProvince = shippingStateOrProvince,
            addressCountry = addressCountry,
            addressStateOrProvince = addressStateOrProvince,
            currencyUnit = currencyUnit,
            firstOrderAt = firstOrderAt?.millis,
            lastOrderAt = lastOrderAt?.millis,
            firstOrderFreeShippingEnabled = firstOrderFreeShippingEnabled == true,
            employeeGrantedFreeShippingEndAt = employeeGrantedFreeShippingEndAt,
            bestLocation = bestLocation?.toShippingCostAddress(),
            taxIdentifiers = businessIdentifiers.map { it.toBusinessIdentifier() },
            insiderExperimentState = bestLocation?.stateOrProvince?.abbreviation ?: insiderExperimentState?.name,
            insiderMemberships = insiderMemberships
                .asSequence()
                // We don't want to list canceled auto-enrolled memberships to not treat these retailers as churned
                .filter { it.channel != Membership.Channel.AUTOMATIC_FREE_TRIAL || it.state != Membership.State.CANCELED }
                .map { it.toLeanMembership() }
                .toList(),
            orderMinimumOverrides = orderMinimumOverrideBrands
                .map { RetailerOrderMinimumOverride(brandToken = it.token.id, brandName = it.name) },
            onlineOnly = onlineOnly,
            socialSeller = socialSeller,
            isReseller = isReseller,
            cartToken = cartToken,
            identityConfirmed = identityConfirmed,
            emailAddress = ownerUser?.emailAddress?.emailAddress,
            localeKey = ownerUser?.localeKey,
        )
    }
}
