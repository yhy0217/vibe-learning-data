// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.address.Country
import com.faire.address.toPriceRegion
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.common.toCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.product.PriceRegion
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS)
@Entity(name = "product_customization_additional_charge_amounts")
@Table(name = "product_customization_additional_charge_amounts")
class DbBackendProductCustomizationAdditionalChargeAmount() :
    DbEntity,
    DbTimestampedEntity(),
    Wireable<ProductCustomizationAdditionalCharge> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductCustomizationAdditionalChargeAmount>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var productCustomization: DbBackendProductCustomization
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var priceRegion: PriceRegion
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var country: Country? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var countryGroup: ProductPriceCountryGroup? = null
        protected set

    @Deprecated("Use chargeAmount instead")
    @Column(name = "price_cents", nullable = false)
    var amountMinor: Long = 0
        protected set

    @Deprecated("Use chargeAmount instead")
    @Column(nullable = false)
    lateinit var currency: CurrencyUnit
        protected set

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

    @Column
    @Version
    var version: Long = 0
        protected set

    internal constructor(
        country: Country? = null,
        countryGroup: ProductPriceCountryGroup? = null,
        priceRegion: PriceRegion,
        priceCents: Long,
        priceCurrencyUnit: CurrencyUnit,
        dbProductCustomization: DbBackendProductCustomization,
    ) : this() {
        require(country != null || countryGroup != null) {
            "Need to specify either Country or CountryGroup"
        }

        this.amountMinor = priceCents
        this.currency = priceCurrencyUnit
        this.productCustomization = dbProductCustomization
        this.country = country
        this.countryGroup = countryGroup
        this.priceRegion = priceRegion
    }

    fun sync(
        session: WriteSession,
        productCustomization: DbBackendProductCustomization,
        additionalCharge: ProductCustomizationEvent.AdditionalChargeAmount,
    ) {
        this.productCustomization = productCustomization

        country = additionalCharge.country
        countryGroup = additionalCharge.countryGroup
        chargeAmount = additionalCharge.chargeAmount
        priceRegion = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup?.toCountryGroup())
            .toPriceRegion()
        deleted = additionalCharge.deleted

        session.update(this)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductCustomizationAdditionalCharge {
        return ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup?.toCountryGroup()),
            additionalCharge = chargeAmount,
        )
    }

    override fun parentEntities(): List<DbEntity>? {
        return listOf(productCustomization)
    }
}
