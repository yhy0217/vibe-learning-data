package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.common.toDateTimeZone
import com.faire.common.toToken
import com.faire.core.cache.Cacheable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.Wireable
import com.faire.core.cache.refresh.RefreshWireCacheOnUpdate
import com.faire.core.email.EmailAddress
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.protos.hasFreeShippingOnEverything
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.privacy.redaction.RedactionPolicy
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.proto.data.StateOrProvince
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.BusinessTypes
import com.faire.retailers.RetailerEvent
import com.faire.retailers.insider.MembershipEligibility
import com.faire.retailers.insider.MembershipEligibility.NOT_ELIGIBLE
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import java.time.Duration
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

private const val MAX_RETAILER_URL_LENGTH = 512

@YawnEntity
@Entity
@Table(name = "retailers")
@RefreshWireCacheOnUpdate
class DbRetailer :
    DbExposedEntity<RETAILER>,
    DbReplicatedEntity<RetailerEvent>,
    DbTimestampedEntity(),
    Wireable<LayoutRetailer>,
    Cacheable<RETAILER, LayoutRetailer> {
    @Transient
    override val id: Id<DbRetailer> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var name: String
        protected set

    @Column
    var identityConfirmed: Boolean = false
        protected set

    /** This is provided by the customer. The url field is from Google places or another provider.  */
    @Column(length = MAX_RETAILER_URL_LENGTH)
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var websiteUrl: String? = null
        protected set

    /** This is the matched business url from Google places or another provider that we can match (for example, on the signup flow).  */
    @Column(length = MAX_RETAILER_URL_LENGTH)
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var url: String? = null
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var insiderExperimentState: LegacyStateOrProvince? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var bestAddressCountry: Country? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var bestAddressState: LegacyStateOrProvince? = null
        protected set

    @Column
    var bestAddressPostalCode: String? = null
        protected set

    @Column
    var bestAddressLatitude: Double? = null
        protected set

    @Column
    var bestAddressLongitude: Double? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var shippingCountry: Country? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var shippingStateOrProvince: StateOrProvince? = null
        protected set

    @Column
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var shippingCity: String? = null
        protected set

    @Column
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var shippingPostalCode: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var country: Country
        protected set

    @Column
    var firstOrderAt: DateTime? = null
        protected set

    @Column
    var lastOrderAt: DateTime? = null
        protected set

    /**
     * Nullable so that "never replicated" stays distinguishable from a genuine `false`. A non-null column
     * defaulted to `false` would make every row replicated before this column existed look definitively
     * ineligible to `FirstOrderFreeShippingRule`, which reads `firstOrderFreeShippingEnabled == true`.
     * Null means "unknown, awaiting backfill"; [sync] only ever writes a value the event actually carried.
     */
    @Column
    var firstOrderFreeShippingEnabled: Boolean? = null
        protected set

    @Column
    var latestMembershipVersion: Long? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var latestMembershipState: Membership.State? = null
        protected set

    @Column
    var latestMembershipCreatedAt: DateTime? = null
        protected set

    /**
     * The latest membership's own token and billing-period bounds.
     *
     * Replicated because `Membership.toLeanMembership()` non-null asserts all three, so any Layout caller reaching
     * `Retailer.leanInsiderMemberships()` on a reconstructed retailer throws without them. `currentPeriodEndAt` is
     * additionally the value `CoreInsiderNuxService` computes the remaining trial-day count from, so there is
     * nothing to approximate it with.
     */
    @Column
    var latestMembershipToken: Token<MEMBERSHIP>? = null
        protected set

    @Column
    var latestMembershipCurrentPeriodStartAt: DateTime? = null
        protected set

    @Column
    var latestMembershipCurrentPeriodEndAt: DateTime? = null
        protected set

    @Column
    var isLatestMembershipActive: Boolean = false
        protected set

    @Column
    var latestMembershipFreeShippingAll: Boolean = false
        protected set

    @Column
    var emailAddress: EmailAddress? = null
        protected set

    /** The token of the active cart for the retailer. Can be null if the retailer has been redacted. */
    @Column
    var cartToken: Token<CART>? = null
        protected set

    @Column
    lateinit var currency: CurrencyUnit

    @Column
    @Enumerated(EnumType.STRING)
    var reportedCreationTime: Retailer.ReportedCreationTime? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var membershipEligibility: MembershipEligibility = NOT_ELIGIBLE

    @Column
    var blacklisted: Boolean = false

    @Column
    var businessType: String? = null

    @Column
    var bankrupted: Boolean? = null

    @Column
    var blockedFromExclusivity: Boolean? = null

    @Column
    var isSocialSeller: Boolean = false

    @Column
    var isReseller: Boolean? = null

    @Column
    var ownerUserToken: Token<USER>? = null

    @Transient
    var ownerChanged: Boolean = false
        protected set

    /**
     * The retailer's storefront address. Third fallback of the ship-to address chain, after the store default and the
     * most recent non-canceled brand order.
     */
    @Column
    var addressToken: Token<ADDRESS>? = null
        protected set

    /**
     * Coordinates of the storefront [addressToken], which exclusivity prefers over the shipping address regardless
     * of whether it carries a postal code. [bestAddressLatitude] cannot stand in: it holds the winner of
     * `AddressUtils.bestLocation`, which falls back to the shipping address whenever the storefront address has no
     * postal code.
     */
    @Column
    var addressLatitude: Double? = null
        protected set

    @Column
    var addressLongitude: Double? = null
        protected set

    @Column
    var bestAddressH3Index: FaireEncodedH3Index? = null
        protected set

    @Column
    var timeZone: DateTimeZone? = null
        protected set

    fun isOnlineOnly(): Boolean {
        return BusinessTypes.isOnlineOnly(businessType) || isSocialSeller
    }

    override fun getCacheName(): String = WIRE_CACHE_NAME

    @Transient
    override var isDirty: Boolean = false
        protected set

    override fun incVersion() {
        version++
    }

    override fun protoAdapter(): ProtoAdapter<LayoutRetailer> = LayoutRetailer.ADAPTER

    override fun setDirty() {
        isDirty = true
    }

    override fun sync(event: RetailerEvent) {
        name = event.name
        identityConfirmed = event.identityConfirmed
        country = event.country
        bestAddressCountry = event.bestAddressCountry
        bestAddressState = event.bestAddressState
        bestAddressPostalCode = event.bestAddressPostalCode
        bestAddressLatitude = event.bestAddressLatitude
        bestAddressLongitude = event.bestAddressLongitude
        shippingCountry = event.shippingCountry
        shippingCity = event.shippingCity
        shippingPostalCode = event.shippingPostalCode
        shippingStateOrProvince = event.shippingStateOrProvince
        insiderExperimentState = event.insiderExperimentState
        // Both fields default to null on RetailerEvent, so a monolith pod that predates them publishes events
        // that omit them. Assigning unconditionally would let such a pod clear an already-replicated value
        // during a mixed-version rollout. Only write what the event actually carried; an explicit `false`
        // still overwrites, since a current writer always populates both. Mirrors DbProductVideo's handling
        // of an absent video payload.
        firstOrderAt = event.firstOrderAt ?: firstOrderAt
        firstOrderFreeShippingEnabled = event.firstOrderFreeShippingEnabled ?: firstOrderFreeShippingEnabled
        lastOrderAt = event.lastOrderAt
        latestMembershipVersion = event.latestMembership?.membershipVersion
        latestMembershipState = event.latestMembership?.state
        latestMembershipCreatedAt = event.latestMembership?.createdAt?.toDateTime()
        latestMembershipToken = event.latestMembership?.token?.toToken()
        latestMembershipCurrentPeriodStartAt = event.latestMembership?.currentPeriodStartAt?.toDateTime()
        latestMembershipCurrentPeriodEndAt = event.latestMembership?.currentPeriodEndAt?.toDateTime()
        isLatestMembershipActive = event.latestMembership?.active == true
        latestMembershipFreeShippingAll = event.latestMembership?.membershipBenefit?.hasFreeShippingOnEverything() == true
        cartToken = event.cartToken
        currency = CurrencyUnit.of(event.currency)
        createdAt = event.createdAt
        reportedCreationTime = event.reportedCreationTime
        membershipEligibility = event.membershipEligibility?.let { MembershipEligibility.valueOf(it) } ?: NOT_ELIGIBLE
        blacklisted = event.blacklisted
        emailAddress = event.emailAddress
        businessType = event.businessType
        bankrupted = event.bankrupted
        blockedFromExclusivity = event.blockedFromExclusivity
        isSocialSeller = event.isSocialSeller
        isReseller = event.isReseller
        val previousOwner = ownerUserToken
        ownerUserToken = event.ownerTokens.firstOrNull()
        ownerChanged = previousOwner != ownerUserToken
        addressToken = event.address?.token?.toToken()
        addressLatitude = event.address?.latitude
        addressLongitude = event.address?.longitude
        bestAddressH3Index = event.bestAddressH3Index?.let { FaireEncodedH3Index(it) }
        timeZone = event.timeZone?.toDateTimeZone()
        sourceVersion = event.version
        websiteUrl = event.websiteUrl
        url = event.url
    }

    override fun syncChildEntities(session: WriteSession, event: RetailerEvent) {
        // We need this for wire cache bump version get affected before saving child entities
        session.flush()
    }

    override fun initialize(session: WriteSession, event: RetailerEvent) {
        token = event.token
    }

    override fun toWire(wireAdapter: WireAdapter): LayoutRetailer {
        return LayoutRetailer(
            token = token.id,
            name = name,
            stateForInsider = insiderExperimentState?.name,
            latestMembershipVersion = latestMembershipVersion,
            latestMembershipState = latestMembershipState,
            latestMembershipCreatedAtMillis = latestMembershipCreatedAt?.millis,
            latestMembershipToken = latestMembershipToken?.id,
            latestMembershipCurrentPeriodStartAtMillis = latestMembershipCurrentPeriodStartAt?.millis,
            latestMembershipCurrentPeriodEndAtMillis = latestMembershipCurrentPeriodEndAt?.millis,
            latestMembershipFreeShippingAll = latestMembershipFreeShippingAll,
            countryCode = country.iso3166alpha3.name,
            bestAddressCountryCode = bestAddressCountry?.iso3166alpha3?.name,
            bestAddressStateCode = bestAddressState?.name,
            bestAddressPostalCode = bestAddressPostalCode,
            identityConfirmed = identityConfirmed,
            createdAtMillis = createdAt.millis,
            firstOrderAtMillis = firstOrderAt?.millis,
            lastOrderedAtMillis = lastOrderAt?.millis,
            firstOrderFreeShippingEnabled = firstOrderFreeShippingEnabled,
            currencyCode = currency.code,
            emailAddress = emailAddress?.emailAddress,
            blacklisted = blacklisted,
            businessType = businessType,
            bankrupted = bankrupted,
            blockedFromExclusivity = blockedFromExclusivity,
            bestAddressH3Index = bestAddressH3Index?.h3Index,
            isOnlineOnly = isOnlineOnly(),
            isSocialSeller = isSocialSeller,
            isReseller = isReseller,
            ownerUserToken = ownerUserToken?.id,
            activeCartToken = cartToken?.id,
            isLatestMembershipActive = isLatestMembershipActive,
            bestAddressLatitude = bestAddressLatitude,
            bestAddressLongitude = bestAddressLongitude,
            shippingCountryCode = shippingCountry?.iso3166alpha3?.name,
            shippingStateOrProvince = shippingStateOrProvince?.name,
            shippingCity = shippingCity,
        )
    }

    companion object {
        const val WIRE_CACHE_NAME = "wire-cache:layout:layout-retailers"
        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Dynamo,
            WireCache.Companion.CacheLevel.Rds,
        )

        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 500_000L,
            dynamoTable = "layout_wire_cache_layout_retailers",
            dynamoAverageTTL = Duration.ofDays(150),
            levels = WIRE_CACHE_LEVELS,
            isLocalizable = false,
        )

        fun WireCache.getRetailer(
            retailerToken: Token<RETAILER>,
        ): LayoutRetailer? {
            return getEntitiesBatchedString(
                WIRE_CACHE_NAME,
                DbRetailer::class.java,
                LayoutRetailer.ADAPTER,
                listOf(retailerToken.id),
            )[retailerToken.id]
        }
    }
}
