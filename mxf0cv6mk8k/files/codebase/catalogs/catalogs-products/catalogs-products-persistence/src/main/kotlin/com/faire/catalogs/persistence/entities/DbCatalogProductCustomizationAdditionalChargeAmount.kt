package com.faire.catalogs.persistence.entities

import com.faire.address.Country
import com.faire.address.toPriceRegion
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.common.toCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductPriceCountryGroup
import com.faire.product.toProductPriceCountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.product.PriceRegion
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_customization_additional_charge_amounts")
class DbCatalogProductCustomizationAdditionalChargeAmount :
    DbTimestampedEntity,
    Wireable<ProductCustomizationAdditionalCharge> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductCustomizationAdditionalChargeAmount>

    @Column
    @Version
    var version: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var productCustomization: DbCatalogProductCustomization
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var country: Country? = null

    @Column
    @Enumerated(EnumType.STRING)
    var countryGroup: ProductPriceCountryGroup? = null

    @Deprecated("Use chargeAmount instead")
    @Column(name = "price_cents", nullable = false)
    var amountMinor: Long = 0

    @Deprecated("Use chargeAmount instead")
    @Column(nullable = false)
    lateinit var currency: CurrencyUnit

    @Column(nullable = false)
    var deleted: Boolean = false

    var chargeAmount: FaireMoney
        get() = moneyOf(amountMinor, currency)
        set(value) {
            amountMinor = value.amountCents!!
            currency = value.currency!!.toCurrencyUnit()!!
        }

    val geoConstraint: GeoConstraint
        get() = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup?.toCountryGroup())

    val priceRegion: PriceRegion
        get() = geoConstraint.toPriceRegion()

    private constructor(
        geoConstraint: GeoConstraint,
        priceCents: Long,
        priceCurrencyUnit: CurrencyUnit,
        dbProductCustomization: DbCatalogProductCustomization,
    ) : super() {
        val country = geoConstraint.country?.let { Country.fromIsoCode(it) }
        val countryGroup = geoConstraint.countryGroup?.toProductPriceCountryGroup()

        require(country != null || countryGroup != null) {
            "Need to specify either Country or CountryGroup"
        }

        this.id = Id.generate()
        this.amountMinor = priceCents
        this.currency = priceCurrencyUnit
        this.productCustomization = dbProductCustomization
        this.country = country
        this.countryGroup = countryGroup
    }

    override fun toWire(wireAdapter: WireAdapter): ProductCustomizationAdditionalCharge {
        return ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraint(
                country = country?.iso3166alpha3,
                countryGroup = countryGroup?.toCountryGroup(),
            ),
            additionalCharge = chargeAmount,
        )
    }

    fun sync(
        session: WriteSession,
        productCustomization: DbCatalogProductCustomization,
        additionalCharge: ProductCustomizationEvent.AdditionalChargeAmount,
    ) {
        this.productCustomization = productCustomization
        country = additionalCharge.country
        countryGroup = additionalCharge.countryGroup
        chargeAmount = additionalCharge.chargeAmount
        session.update(this)
    }

    override fun parentEntities(): List<DbEntity> {
        return listOfNotNull(
            productCustomization,
            productCustomization.product,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            geoConstraint: GeoConstraint,
            price: FaireMoney,
            dbProductCustomization: DbCatalogProductCustomization,
        ): DbCatalogProductCustomizationAdditionalChargeAmount {
            val dbAdditionalChargeAmount = DbCatalogProductCustomizationAdditionalChargeAmount(
                geoConstraint = geoConstraint,
                priceCents = requireNotNull(price.amountCents) { "Price should have amountCents not null" },
                priceCurrencyUnit = CurrencyUnit.of(price.currency),
                dbProductCustomization = dbProductCustomization,
            )

            dbProductCustomization.allAdditionalChargeAmounts.add(dbAdditionalChargeAmount)
            session.save(dbAdditionalChargeAmount)
            return dbAdditionalChargeAmount
        }
    }
}
