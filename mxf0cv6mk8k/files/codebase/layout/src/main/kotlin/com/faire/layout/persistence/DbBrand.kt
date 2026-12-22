package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.address.RetailerRegions
import com.faire.brand.BrandLocalizedDataEvent
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.currencyOf
import com.faire.common.toFaireCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.Cacheable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.refresh.RefreshWireCacheOnUpdate
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.brand.tags.BrandTag
import com.faire.proto.data.Badge
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.layout.LayoutBrand
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import java.time.Duration
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.OrderColumn
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brands")
@RefreshWireCacheOnUpdate
internal class DbBrand :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<BrandEvent>,
    SerializableForHibernateBugHHH7668,
    Cacheable<BRAND, LayoutBrand> {
    @Transient
    override val id: Id<DbBrand> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var name: String

    @Column
    var active: Boolean = false

    @Column
    var firstActiveAt: DateTime? = null

    @Column
    var score: Long? = null

    @Column
    var numberOfStockists: Int? = null

    @Column
    var selectedForInternationalBestSellers: Boolean? = null

    @Column
    var isInternal: Boolean? = false

    @Column
    var leadTimeDays: Long? = null

    @Column
    var lowerBoundLeadTimeDays: Long? = null

    @Column
    var upperBoundLeadTimeDays: Long? = null

    @Column
    @Enumerated(EnumType.STRING)
    var shipsFromState: LegacyStateOrProvince? = null

    @Column
    @Enumerated(EnumType.STRING)
    var shipsFromCountry: Country? = null

    @Column
    @Enumerated(EnumType.STRING)
    var providedShipsFromCountry: Country? = null

    @Column
    var shipsFromAddressToken: Token<ADDRESS>? = null

    @Column
    var hideChat: Boolean? = null

    @Column
    @Enumerated(EnumType.STRING)
    var basedInState: LegacyStateOrProvince? = null

    @Column
    @Enumerated(EnumType.STRING)
    var basedInCountry: Country? = null

    @Column
    var basedInCity: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var madeInCountry: Country? = null

    val firstOrderMinimumAmountCents: Long?
        get() = minimums.singleOrNull {
            it.currency == CurrencyUnit.USD && it.retailerRegion == RetailerRegions.USA_RETAILER_REGION
        }
            ?.firstOrderMinimumAmountCents

    val reorderMinimumAmountCents: Long?
        get() = minimums.singleOrNull {
            it.currency == CurrencyUnit.USD && it.retailerRegion == RetailerRegions.USA_RETAILER_REGION
        }
            ?.reorderMinimumAmountCents

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token")
    val minimums = mutableListOf<DbBrandMinimum>()

    @Column
    var forbidsSocialMediaOnlyRetailers: Boolean = false

    @Column
    var forbidsOnlineOnlyRetailers: Boolean = false

    @Column
    var forbidsBusinessUseBuyers: Boolean = false

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token")
    val restrictedGeos = mutableListOf<DbRestrictedGeo>()

    @Column
    var activeProductsCount: Long? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profile_image_token")
    var profileImage: DbLayoutImage? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "squared_image_token")
    var squaredImage: DbLayoutImage? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "logo_image_token")
    var logoImage: DbLayoutImage? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "brand_images",
        joinColumns = [JoinColumn(name = "brand_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token")],
    )
    var images = mutableSetOf<DbLayoutImage>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "brand_story_images",
        joinColumns = [JoinColumn(name = "brand_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token")],
    )
    @OrderColumn(name = "order_index")
    var storyImages = mutableListOf<DbLayoutImage>()

    @Column
    var isZipCodeProtectionEnabled: Boolean? = null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var primaryCategory: Brand.PrimaryCategory

    /** Currency for the brand's catalog and brand portal experience */
    @Column
    lateinit var shopCurrency: CurrencyUnit

    /** Deprecated and out of sync. Don't use. */
    @Column
    @Deprecated(message = "Out of sync. Don't use.")
    var hasAvailableProduct: Boolean = false

    /** True if the brand is a top shop in the active cycle. */
    @Column
    var isCurrentlyTopShop: Boolean = false

    @Column
    var isExclusivityEnabled: Boolean = false

    @Column
    var vacationStartDate: DateTime? = null

    @Column
    var vacationEndDate: DateTime? = null

    @Column
    var vacationBannerText: String? = null

    @Column
    var lastProductAddedAt: DateTime? = null

    // We have to use @OneToMany to avoid the N+1 problem.
    // The database has a unique key that ensures we only ever have one walkthrough per brand.
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token")
    val walkthroughs = mutableListOf<DbBrandWalkthrough>()

    // Fake OneToMany, actually OneToOne but avoiding N+1 issue
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brandToken", referencedColumnName = "token")
    val brandAccounts: MutableList<DbBrandAccount> = mutableListOf()

    @Column
    var sourceCreatedAt: DateTime? = null

    @Column
    var ownerUserToken: Token<USER>? = null

    @Column
    @Enumerated(EnumType.STRING)
    var fulfilledByFaireStatus: FulfilledByFaireStatusType = FulfilledByFaireStatusType.NOT_ENROLLED

    @Column
    var forceEnableFaireDirect: Boolean? = null

    @Column
    var tokenAlias: String? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var state: Brand.State = Brand.State.NEW

    @Column
    var description: String? = null

    @Column
    var instagramHandle: String? = null

    @Column
    var videoUrl: String? = null

    @Column
    var creationYear: Int? = null

    // Must be ArrayList: Layout's @SerializeAsJson registry keys on the erased field type, and java.util.List is
    // already taken by other columns with a different element type.
    // Nullable so that a row written before this column existed (or by a writer that never set it) loads as null
    // instead of null-ing a non-null field, which JsonMessageType does for a NULL column.
    @Column(name = "badges")
    @SerializeAsJson
    protected var _badges: ArrayList<Badge>? = null

    var badges: List<Badge>
        get() = _badges.orEmpty()
        set(value) {
            _badges = ArrayList(value)
        }

    @Column
    var url: String? = null

    @Column
    var acceptsReturns: Boolean? = null

    @Column(name = "brand_tags")
    @SerializeAsJson
    protected var _brandTags: LinkedHashSet<BrandTag>? = null

    var brandTags: Set<BrandTag>
        get() = _brandTags.orEmpty()
        set(value) {
            _brandTags = LinkedHashSet(value)
        }

    override fun getCacheName(): String = WIRE_CACHE_NAME

    @Transient
    override var isDirty: Boolean = false
        protected set

    override fun incVersion() {
        version++
    }

    override fun protoAdapter(): ProtoAdapter<LayoutBrand> = LayoutBrand.ADAPTER

    override fun setDirty() {
        isDirty = true
    }

    override fun sync(event: BrandEvent) {
        name = event.name
        active = event.active
        score = event.score
        firstActiveAt = event.firstActiveAt
        numberOfStockists = event.numberOfStockists
        selectedForInternationalBestSellers = event.selectedForInternationalBestSellers
        isInternal = event.isInternal
        leadTimeDays = event.leadTimeDays
        lowerBoundLeadTimeDays = event.lowerBoundLeadTimeDays
        upperBoundLeadTimeDays = event.upperBoundLeadTimeDays
        shipsFromState = event.shipsFromState
        shipsFromCountry = event.inferredShipsFromCountry
        providedShipsFromCountry = event.shipsFromCountry
        basedInState = event.basedInState
        basedInCountry = event.basedInCountry
        basedInCity = event.basedInCity
        madeInCountry = event.madeInCountry
        forbidsOnlineOnlyRetailers = event.forbidsOnlineOnlyRetailers == true
        forbidsSocialMediaOnlyRetailers = event.forbidsSocialMediaOnlyRetailers == true
        forbidsBusinessUseBuyers = event.forbidsBusinessUseBuyers == true
        activeProductsCount = event.activeProductsCount
        isZipCodeProtectionEnabled = event.isZipCodeProtectionEnabled
        isExclusivityEnabled = event.isExclusivityEnabled == true
        primaryCategory = event.primaryCategory
        shopCurrency = currencyOf(event.shopCurrency)!!
        isCurrentlyTopShop = event.isCurrentlyTopShop
        vacationStartDate = event.vacation?.startDate ?: event.vacationStartDate
        vacationEndDate = event.vacation?.endDate ?: event.vacationEndDate
        vacationBannerText = event.vacation?.bannerText ?: event.vacationBannerText
        lastProductAddedAt = event.lastProductAddedAt
        ownerUserToken = event.ownerUserToken
        fulfilledByFaireStatus = event.fulfilledByFaireStatus
        forceEnableFaireDirect = event.forceEnableFaireDirect
        tokenAlias = event.tokenAlias
        state = event.state
        description = event.description
        hideChat = event.hideChat
        instagramHandle = event.instagramHandle
        videoUrl = event.videoUrl
        creationYear = event.creationYear
        badges = event.badges
        url = event.url
        acceptsReturns = event.acceptsReturns
        brandTags = event.brandTags
        sourceVersion = event.version
        sourceCreatedAt = event.createdAt
    }

    override fun syncChildEntities(
        session: WriteSession,
        event: BrandEvent,
    ) {
        shipsFromAddressToken = event.shipsFromAddress?.let { DbAddress.Factory.getOrCreate(session, it).token }

        // Delete by batch for efficiency
        @Suppress("DoNotUseNativeQueries")
        session.hibernateSession()
            .createNativeQuery("DELETE FROM brand_minimums WHERE brand_token = :brand_token")
            .setParameter("brand_token", event.token.id)
            .executeUpdate()

        session.flush()

        minimums.clear()
        minimums.addAll(
            (event.minimums ?: listOf()).mapNotNull { minimum ->
                DbBrandMinimum.Factory.maybeCreate(session, this, minimum)
            },
        )

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = restrictedGeos,
            createsAndUpdates =
            event.restrictedGeoConstraints.map { DbRestrictedGeo.Factory.getRestrictedGeoId(this.token, it) } +
                event.forbiddenStates.map { DbRestrictedGeo.Factory.getRestrictedGeoId(this.token, it) },
            getUniqueIdentifierFromInput = { restrictedGeoId -> restrictedGeoId },
            getUniqueIdentifierFromDbEntity = { restrictedGeo -> restrictedGeo.cid },
            createDbEntity = { restrictedGeo -> DbRestrictedGeo.Factory.create(session, restrictedGeo) },
            updateDbEntity = { _, _ ->
                // do nothing, we don't update existing restricted geos
            },
            deleteDbEntity = { session.delete(it) },
        )

        // Some old brands created in March 2019 and earlier have profileImage == squaredImage
        // We don't want to delete the image if it's still referenced by the other field
        profileImage = DbLayoutImage.syncImage(
            session = session,
            currentImage = profileImage,
            newImage = event.profileImage,
        )
        squaredImage = DbLayoutImage.syncImage(
            session = session,
            currentImage = squaredImage,
            newImage = event.squaredImage,
        )
        logoImage = DbLayoutImage.syncImage(
            session = session,
            currentImage = logoImage,
            newImage = event.logoImage,
        )

        val newImages = DbLayoutImage.syncImages(session, images, event.images)
        images.clear()
        images.addAll(newImages)

        val syncedStoryImages = DbLayoutImage.syncImages(session, storyImages.toSet(), event.storyImages.toSet())
        val syncedStoryImagesByToken = syncedStoryImages.associateBy { it.token.id }
        storyImages = event.storyImages.mapNotNull { image -> image.token?.let { syncedStoryImagesByToken[it] } }
            .toMutableList()
    }

    override fun toWire(wireAdapter: WireAdapter): LayoutBrand {
        return LayoutBrand(
            token = token.id,
            active = active,
            name = name,
            score = score,
            firstActiveAt = firstActiveAt?.millis,
            numberOfStockists = numberOfStockists,
            selectedForInternationalBestSellers = selectedForInternationalBestSellers == true,
            isInternal = isInternal == true,
            leadTimeDays = leadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            shipsFromCountry = shipsFromCountry?.iso3166alpha3?.name,
            shipsFrom = providedShipsFromCountry?.iso3166alpha3?.name,
            shipsFromAddressToken = shipsFromAddressToken?.id,
            hideChat = hideChat,
            basedInState = basedInState?.name,
            basedInCountry = basedInCountry?.iso3166alpha3?.name,
            basedInCity = basedInCity,
            madeInCountry = madeInCountry?.iso3166alpha3?.name,
            forbidsSocialMediaOnlyRetailers = forbidsSocialMediaOnlyRetailers,
            forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers,
            forbidsBusinessUseBuyers = forbidsBusinessUseBuyers,
            isExclusivityEnabled = isExclusivityEnabled,
            isZipCodeProtectionEnabled = isZipCodeProtectionEnabled,
            primaryCategory = primaryCategory,
            shopCurrency = shopCurrency.toFaireCurrencyUnit(),
            activeProductsCount = activeProductsCount,
            profileImage = profileImage?.toWire(),
            squaredImage = squaredImage?.toWire(),
            logoImage = logoImage?.toWire(),
            images = images.map { it.toWire() },
            storyImages = storyImages.map { it.toWire() },
            firstOrderMinimumAmount = firstOrderMinimumAmountCents?.let { moneyOf(it, USD) },
            reorderMinimumAmount = reorderMinimumAmountCents?.let { moneyOf(it, USD) },
            minimums = minimums.map { wireAdapter.toWire(it) },
            restrictedGeoConstraints = restrictedGeos.mapNotNull { it.geoConstraint },
            forbiddenStates = restrictedGeos.mapNotNull { it.state?.name },
            vacationStartDate = vacationStartDate?.millis,
            vacationEndDate = vacationEndDate?.millis,
            vacationBannerText = vacationBannerText,
            isTopShop = if (isCurrentlyTopShop) true else null,
            lastProductAddedAt = lastProductAddedAt?.millis,
            sourceCreatedAt = sourceCreatedAt?.millis,
            ownerUserToken = ownerUserToken?.id,
            fulfilledByFaireStatus = fulfilledByFaireStatus,
            forceEnableFaireDirect = forceEnableFaireDirect,
            tokenAlias = tokenAlias,
            state = state,
            description = description,
            instagramHandle = instagramHandle,
            videoUrl = videoUrl,
            creationYear = creationYear?.toLong(),
            badges = badges,
            url = url,
            acceptsReturns = acceptsReturns,
            brandTags = brandTags.toList(),
        )
    }

    override fun initialize(session: WriteSession, event: BrandEvent) {
        token = event.token
    }

    @YawnEntity
    @Entity
    @Table(name = "brands_localized_data")
    internal class DbLocalizedData :
        DbTimestampedEntity(),
        DbReplicatedEntity<BrandLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData>,
        SerializableForHibernateBugHHH7668 {
        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "brand_token", updatable = false, nullable = false)
            var brandToken: Token<BRAND>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId
            protected set

        @Column
        @Version
        var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        @Column
        var description: String? = null
            protected set

        override fun sync(event: BrandLocalizedDataEvent) {
            description = event.descriptionTranslation?.text
            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: BrandLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                brandToken = event.parentToken,
            )
        }
    }

    companion object {
        const val WIRE_CACHE_NAME = "wire-cache:layout:layout-brands"

        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Dynamo,
            WireCache.Companion.CacheLevel.Rds,
        )

        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 500_000L,
            dynamoTable = "layout_wire_cache_layout_brands",
            dynamoAverageTTL = Duration.ofDays(150),
            levels = WIRE_CACHE_LEVELS,
            isLocalizable = false,
        )

        fun WireCache.getBrandsByTokens(brandTokens: Collection<Token<BRAND>>): Map<Token<BRAND>, LayoutBrand> {
            return getEntitiesBatchedString(
                WIRE_CACHE_NAME,
                DbBrand::class.java,
                LayoutBrand.ADAPTER,
                brandTokens.map { it.id },
            ).mapKeys { it.key.toToken() }
        }

        fun WireCache.getBrand(brandToken: Token<BRAND>): LayoutBrand = getEntity(
            WIRE_CACHE_NAME,
            DbBrand::class.java,
            LayoutBrand.ADAPTER,
            brandToken.id,
        )
    }
}
