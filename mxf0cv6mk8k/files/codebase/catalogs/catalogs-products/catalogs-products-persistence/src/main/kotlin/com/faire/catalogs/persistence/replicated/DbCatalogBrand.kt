package com.faire.catalogs.persistence.replicated

import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.brand.BrandLocalizedDataEvent
import com.faire.brands.BrandEvent
import com.faire.catalogs.persistence.replicated.entities.DbCatalogUser
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityIdentifier
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.privacy.redaction.RedactionPolicy
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction.IGNORE
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import java.io.Serializable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.BRAND_CORE)
@YawnEntity
@Entity
@Table(name = "brands")
class DbCatalogBrand :
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<BrandEvent>,
    DbCatalogLocalizableEntity<DbCatalogBrand.DbLocalizedData>,
    SerializableForHibernateBugHHH7668 {
    @Column
    override lateinit var id: Id<DbCatalogBrand>
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var name: String
        protected set

    @Column
    var active: Boolean = false
        protected set

    @Column
    var catalogBuildLocaleKey: LocaleKey? = null
        protected set

    /** Currency for the brand's catalog and brand portal experience */
    @Column
    var shopCurrency: CurrencyUnit = USD
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_user_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = IGNORE)
    var owner: DbCatalogUser? = null

    @Column(name = "owner_user_token")
    var ownerUserToken: Token<USER>? = null

    @Column
    var handMade: Boolean? = null
        protected set

    @Column
    var womenOwned: Boolean? = null
        protected set

    /** The country where the brand specified they were based. */
    @Column
    @Enumerated(EnumType.STRING)
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var basedIn: Country? = null
        protected set

    /** The country where the brand specified their products are made. */
    @Column
    @Enumerated(EnumType.STRING)
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var madeIn: Country? = null
        protected set

    /** Shipping country provided by brand  */
    @Column
    @Enumerated(EnumType.STRING)
    var shipsFrom: Country? = null
        protected set

    /**
     * Maybe the owner's address country if known.
     * If not, maybe the shipping country provided by brand.
     * If not, maybe the country where the brand specified they were based.
     *
     * See [DbBrand.shipsFromCountry()] in monolith.
     */
    @Column
    @Enumerated(EnumType.STRING)
    var inferredShipsFrom: Country? = null
        protected set

    /**
     * Potentially slightly different from both shipsFrom and inferredShipsFrom.
     *
     * inferredShipsFrom uses the first non-USA country but this field is based on the default selected by the brand.
     */
    @Column
    @Enumerated(EnumType.STRING)
    var defaultShipsFromCountry: Country? = null
        protected set

    @Column
    var lowStockLeadTimeDays: Int? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var primaryCategory: Brand.PrimaryCategory? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var fulfilledByFaireStatus: FulfilledByFaireStatusType = FulfilledByFaireStatusType.NOT_ENROLLED
        protected set

    val isFbfBrand: Boolean
        get() = FaireFulfillmentEligibilityChecker.isFbfBrandStatusType(fulfilledByFaireStatus)

    val isFbfEnrolledOrPreEnrolled: Boolean
        get() = FaireFulfillmentEligibilityChecker.isFbfEnrolledOrPreEnrolledStatusType(fulfilledByFaireStatus)

    /** Mirrors [com.faire.brand.DbBrand.shipsFromCountry] for Braze recipient resolution in catalogs. */
    fun shipsFromCountry(): Country {
        return shipsFrom ?: inferredShipsFrom ?: defaultShipsFromCountry ?: basedIn ?: USA
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token")
    override var localizedData = mutableListOf<DbLocalizedData>()
        protected set

    override fun sync(event: BrandEvent) {
        token = event.token
        name = event.name
        active = event.active
        handMade = event.brandValues.handMade
        womenOwned = event.brandValues.womenOwned
        catalogBuildLocaleKey = event.catalogBuildLocaleKey
        shopCurrency = CurrencyUnit.of(event.shopCurrency)
        ownerUserToken = event.ownerUserToken
        basedIn = event.basedInCountry
        madeIn = event.madeInCountry
        shipsFrom = event.shipsFromCountry
        inferredShipsFrom = event.inferredShipsFromCountry
        defaultShipsFromCountry = event.defaultShippingCountry
        lowStockLeadTimeDays = event.lowStockLeadTimeDays
        primaryCategory = event.primaryCategory
        fulfilledByFaireStatus = event.fulfilledByFaireStatus
    }

    override fun initialize(session: WriteSession, event: BrandEvent) {
        id = Id.generate()
    }

    @YawnEntity
    @Entity
    @Table(name = "brands_localized_data")
    class DbLocalizedData :
        DbLocalizedEntity(),
        DbReplicatedEntity<BrandLocalizedDataEvent>,
        Serializable {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column(name = "brand_token")
        lateinit var brandToken: Token<BRAND>
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var descriptionTranslation: DbCatalogTranslation? = null
            protected set

        @Column
        @Version
        override var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        override fun initialize(session: WriteSession, event: BrandLocalizedDataEvent) {
            this.id = Id.generate()
        }

        override fun sync(event: BrandLocalizedDataEvent) {
            brandToken = event.parentToken
            localeId = event.localeKey.toLocaleId()
            country = event.localeKey.country
            language = event.localeKey.language
            sourceVersion = event.version
        }

        override fun syncChildEntities(session: WriteSession, event: BrandLocalizedDataEvent) {
            if (event.descriptionTranslation == null) {
                this.descriptionTranslation = null
            } else if (descriptionTranslation == null) {
                this.descriptionTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogBrand::class,
                    localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                        entityToken = event.parentToken,
                        entityId = null,
                    ),
                    property = DbLocalizedData::descriptionTranslation,
                    localeKey = event.localeKey,
                    translation = event.descriptionTranslation!!,
                )
            } else {
                this.descriptionTranslation?.syncToTranslation(
                    session = session,
                    translation = event.descriptionTranslation!!,
                )
            }
        }
    }
}
