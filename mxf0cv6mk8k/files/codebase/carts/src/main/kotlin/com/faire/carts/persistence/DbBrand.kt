package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.brands.BrandEvent
import com.faire.carts.proto.CartBrandCacheable
import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toCurrencyUnit
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.cache.Cacheable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.getProtoAdapter
import com.faire.core.cache.refresh.RefreshWireCacheOnUpdate
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.money.moneyOf
import com.faire.core.protos.getCountry
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.promocodes.PromoCodeBrand
import com.faire.proto.data.Address
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.data.StateOrProvince
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction.IGNORE
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@IdClass(DbBrand.PrimaryKey::class)
@Table(name = "brands")
@RefreshWireCacheOnUpdate
internal class DbBrand :
    DbEntity,
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<BrandEvent>,
    Cacheable<BRAND, CartBrandCacheable> {
    // This is a workaround so we can make `token` the primary key
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrand> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbBrand> = Id.of(0)

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var name: String
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var active: Boolean = false
        protected set

    val firstOrderMinimumAmountCents: Long?
        get() = getUsaBrandMinimum()?.firstOrderMinimumAmountCents

    val reorderMinimumAmountCents: Long?
        get() = getUsaBrandMinimum()?.reorderMinimumAmountCents

    private fun getUsaBrandMinimum(): DbBrandMinimum? {
        return minimums
            .singleOrNull { it.currency == USD && it.country == Country.USA }
    }

    @Column
    var vacationStartDate: DateTime? = null
        protected set

    @Column
    var vacationEndDate: DateTime? = null
        protected set

    @Column
    var leadTimeDays: Long? = null
        protected set

    @Column
    var lowerBoundLeadTimeDays: Long? = null
        protected set

    @Column
    var upperBoundLeadTimeDays: Long? = null
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var forbidsSocialMediaOnlyRetailers: Boolean = false
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var forbidsOnlineOnlyRetailers: Boolean = false
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var forbidsBusinessUseBuyers: Boolean = false
        protected set

    @Column
    @Enumerated(STRING)
    var fulfilledByFaireStatus: FulfilledByFaireStatusType = FulfilledByFaireStatusType.NOT_ENROLLED

    fun brandConfigForbidsSocialMediaOnlyRetailers(): Boolean {
        return forbidsOnlineOnlyRetailers || forbidsSocialMediaOnlyRetailers
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", updatable = false)
    val restrictedGeos = mutableListOf<DbRestrictedGeo>()

    // We have to use @OneToMany to avoid the N+1 problem.
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token")
    val walkthroughs = mutableListOf<DbBrandWalkthrough>()

    @Column
    @Enumerated(STRING)
    var basedIn: Country? = null
        protected set

    @Column
    @Enumerated(STRING)
    var shipsFrom: Country? = null
        protected set

    @Column
    @Enumerated(STRING)
    var madeIn: Country? = null
        protected set

    @Column
    @Enumerated(STRING)
    var inferredShipsFrom: Country? = null
        protected set

    @Column
    @Enumerated(STRING)
    var basedInState: LegacyStateOrProvince? = null
        protected set

    @Column
    var allowsScheduledOrders = false
        protected set

    @Column
    @Enumerated(STRING)
    var defaultShippingCountry: Country? = null
        protected set

    @Column
    @Enumerated(STRING)
    var defaultShippingState: StateOrProvince? = null
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profile_image_token")
    var profileImage: DbImage? = null
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shipping_address_token")
    var shippingAddress: DbAddress? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token")
    val minimums = mutableListOf<DbBrandMinimum>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token")
    var businessIdentifiers: MutableList<DbBrandBusinessIdentifier> = mutableListOf()

    @Column
    var numberOfStockists: Int? = null

    @Column
    var firstActiveAt: DateTime? = null

    @Column
    lateinit var shopCurrency: CurrencyUnit

    @Column
    var hasAvailableProduct: Boolean = false

    @Column
    var isCurrentlyTopShop: Boolean = false

    @Column
    lateinit var updatedAt: DateTime

    @Column
    var ownerUserToken: Token<USER>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ownerUserToken", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = IGNORE)
    var owner: DbUser? = null

    // Fake OneToMany, actually OneToOne but avoiding N+1 issue
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brandToken", referencedColumnName = "token")
    private var brandAccounts: MutableList<DbBrandAccount> = mutableListOf()

    val brandAccount: DbBrandAccount?
        get() = brandAccounts.singleOrNull()

    @Transient
    override var isDirty: Boolean = false
        protected set

    override fun getCacheName(): String = WIRE_CACHE_NAME

    override fun setDirty() {
        this.isDirty = true
    }

    override fun incVersion() {
        this.version += 1
    }

    override fun protoAdapter(): ProtoAdapter<CartBrandCacheable> = getProtoAdapter()

    override fun sync(event: BrandEvent) {
        token = event.token
        name = event.name
        active = event.active
        vacationStartDate = event.vacation?.startDate ?: event.vacationStartDate
        vacationEndDate = event.vacation?.endDate ?: event.vacationEndDate
        leadTimeDays = event.leadTimeDays
        lowerBoundLeadTimeDays = event.lowerBoundLeadTimeDays
        upperBoundLeadTimeDays = event.upperBoundLeadTimeDays
        basedIn = event.basedInCountry
        shipsFrom = event.shipsFromCountry
        madeIn = event.madeInCountry
        inferredShipsFrom = event.inferredShipsFromCountry
        basedInState = event.basedInState
        defaultShippingCountry = event.defaultShippingCountry
        defaultShippingState = event.defaultShippingState
        forbidsOnlineOnlyRetailers = event.forbidsOnlineOnlyRetailers == true
        forbidsSocialMediaOnlyRetailers = event.forbidsSocialMediaOnlyRetailers == true
        forbidsBusinessUseBuyers = event.forbidsBusinessUseBuyers == true
        allowsScheduledOrders = event.allowsScheduledOrders == true
        numberOfStockists = event.numberOfStockists
        firstActiveAt = event.firstActiveAt
        shopCurrency = event.shopCurrency.toCurrencyUnit()!!
        isCurrentlyTopShop = event.isCurrentlyTopShop
        ownerUserToken = event.ownerUserToken
        fulfilledByFaireStatus = event.fulfilledByFaireStatus
    }

    override fun syncChildEntities(session: WriteSession, event: BrandEvent) {
        session.hibernateSession()
            .createNativeQuery("DELETE FROM brand_minimums WHERE brand_token = :brand_token")
            .setParameter("brand_token", event.token.id)
            .executeUpdate()
        session.flush()

        minimums.clear()
        minimums.addAll(
            (event.minimums ?: listOf()).mapNotNull { minimum ->
                DbBrandMinimum.Factory.maybeCreate(session, token, minimum)
            },
        )

        // Sync RestrictedGeo's.
        val geoConstraintEvents = event.restrictedGeoConstraints.map { geoConstraint ->
            RestrictedGeoId(event.token, geoConstraint.getCountry()?.name ?: "", geoConstraint.countryGroup?.value ?: 0, "")
        } + event.forbiddenStates.mapNotNull { forbiddenState ->
            val stateName = LegacyStateOrProvince.from(forbiddenState)?.name
            stateName?.let { RestrictedGeoId(event.token, "", 0, it) }
        }

        syncChildCollection(
            session,
            restrictedGeos,
            geoConstraintEvents.associateBy { it },
            { entity -> entity.cid.copy(id = Id.of(0)) },
            { geoConstraint -> DbRestrictedGeo.Factory.create(session, this, geoConstraint) },
        )

        session.hibernateSession()
            .createNativeQuery("DELETE FROM brand_business_identifiers WHERE brand_token = :brand_token")
            .setParameter("brand_token", event.token.id)
            .executeUpdate()
        session.flush()

        businessIdentifiers.clear()
        businessIdentifiers.addAll(
            event.businessIdentifiers.map { businessIdentifier ->
                DbBrandBusinessIdentifier.Factory.create(session, token, businessIdentifier)
            },
        )

        syncProfileImage(session, event.profileImage)

        syncShippingAddress(session, event.shipsFromAddress)
    }

    override fun initialize(session: WriteSession, event: BrandEvent) = Unit

    // Don't delete images since they can be shared across brands in staging right now
    private fun syncProfileImage(session: WriteSession, newProfileImage: Image?) {
        profileImage = if (newProfileImage != null) {
            DbImage.Factory.maybeCreate(session, newProfileImage)
        } else {
            null
        }
    }

    private fun syncShippingAddress(session: WriteSession, newAddress: Address?) {
        when {
            newAddress != null && shippingAddress == null -> {
                shippingAddress = DbAddress.Factory.getOrCreate(session, newAddress)
            }
            // Already linked to this row, so leave it untouched. These columns belong to the versioned
            // AddressEvent stream; the inline snapshot is an unversioned copy that can be older, and
            // DbAddress.sync(Address) writes no sourceVersion, so an overwrite here would be invisible to any
            // staleness check. Same reasoning as DbAddress.Factory.getOrCreate, which the other branches use.
            newAddress != null && newAddress.token == shippingAddress!!.token.id -> Unit
            newAddress != null && newAddress.token != shippingAddress!!.token.id -> {
                session.delete(shippingAddress!!)
                shippingAddress = DbAddress.Factory.getOrCreate(session, newAddress)
            }
            newAddress == null && shippingAddress != null -> {
                session.delete(shippingAddress!!)
                shippingAddress = null
            }
        }
    }

    override fun toWire(wireAdapter: WireAdapter): CartBrandCacheable {
        return CartBrandCacheable(
            token = token.id,
            name = name,
            firstOrderMinimumAmount = firstOrderMinimumAmountCents?.let { moneyOf(it, USD) },
            reorderMinimumAmount = reorderMinimumAmountCents?.let { moneyOf(it, USD) },
            minimums = minimums.map { it.toBrandMinimum() },
            defaultShippingCountry = defaultShippingCountry?.iso3166alpha3?.name,
            defaultShippingState = defaultShippingState,
            shipsFromAddress = shippingAddress?.let { wireAdapter.toWire(it) },
            basedIn = basedIn?.iso3166alpha3?.name,
            shipsFrom = shipsFrom?.iso3166alpha3?.name,
            inferredShipsFrom = inferredShipsFrom?.iso3166alpha3?.name,
            basedInState = basedInState?.name,
            businessIdentifiers = businessIdentifiers.map { it.toBusinessIdentifier() }.toList(),
            leadTimeDays = leadTimeDays,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            profileImage = profileImage?.toImage(),
            vacationStartDate = vacationStartDate?.millis,
            vacationEndDate = vacationEndDate?.millis,
            allowsScheduledOrders = allowsScheduledOrders,
            shopCurrency = shopCurrency.toFaireCurrencyUnit(),
            forbidsSocialMediaOnlyRetailers = forbidsSocialMediaOnlyRetailers,
            forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers,
            forbidsBusinessUseBuyers = forbidsBusinessUseBuyers,
            restrictedGeos = restrictedGeos.mapNotNull { it.geoConstraint },
            forbiddenStates = restrictedGeos.mapNotNull { it.state?.name },
            isCurrentlyTopShop = isCurrentlyTopShop,
            firstActiveAt = firstActiveAt?.millis,
            numberOfStockists = numberOfStockists,
            fulfilledByFaireStatus = fulfilledByFaireStatus,
            active = active,
        )
    }

    fun toPromoCodeBrand(): PromoCodeBrand {
        return PromoCodeBrand(
            token = token,
            shipsFromCountry = inferredShipsFrom,
        )
    }

    companion object {
        const val WIRE_CACHE_NAME = "carts-wire-cache:brands"
        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Rds,
        )
        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 50_000L,
            levels = WIRE_CACHE_LEVELS,
            isLocalizable = false,
        )
    }
}

internal fun CartBrand.brandConfigForbidsSocialMediaOnlyRetailers(): Boolean {
    return forbidsOnlineOnlyRetailers || forbidsSocialMediaOnlyRetailers
}
