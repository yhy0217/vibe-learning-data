package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.layout.persistence.DbProductCustomizationAdditionalChargeAmount.ProductCustomizationAdditionalChargeAmountId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.PricingGeoKey
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.geo.GeoConstraint
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_customization_additional_charge_amounts")
internal class DbProductCustomizationAdditionalChargeAmount :
    DbCompositeKeyEntity<
        ProductCustomizationAdditionalChargeAmountId,
        DbProductCustomizationAdditionalChargeAmount,
        >,
    Wireable<ProductCustomizationAdditionalCharge> {
    @Embeddable
    internal data class ProductCustomizationAdditionalChargeAmountId(
        @Column(name = "product_customization_token")
        var productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,

        @Column(name = "geo_key")
        var geoKey: String,
    ) : CompositeId<DbProductCustomizationAdditionalChargeAmount> {
        override val id: Id<DbProductCustomizationAdditionalChargeAmount>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: ProductCustomizationAdditionalChargeAmountId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    private var country: Country? = null

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    private var countryGroup: CountryGroup? = null

    @Column(nullable = true)
    var amountCents: Long? = null

    @Column(nullable = true)
    var currency: CurrencyUnit? = null

    val geoKey: String
        get() = cid.geoKey

    val geoConstraint: GeoConstraint
        get() = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup)

    override fun toWire(wireAdapter: WireAdapter): ProductCustomizationAdditionalCharge {
        return ProductCustomizationAdditionalCharge(
            geoConstraint = geoConstraint,
            additionalCharge = FaireMoney(amountCents = amountCents, currency = currency?.code),
        )
    }

    private constructor(
        charge: ProductCustomizationEvent.AdditionalChargeAmount,
        productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
    ) : super() {
        cid = ProductCustomizationAdditionalChargeAmountId(
            productCustomizationToken = productCustomizationToken,
            geoKey = PricingGeoKey.of(charge.country, charge.countryGroup?.toCountryGroup()),
        )
        sync(charge)
    }

    internal fun sync(charge: ProductCustomizationEvent.AdditionalChargeAmount) {
        country = charge.country
        countryGroup = charge.countryGroup?.toCountryGroup()
        amountCents = charge.chargeAmount.amountCents
        currency = charge.chargeAmount.currencyUnit()
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            charge: ProductCustomizationEvent.AdditionalChargeAmount,
            customization: DbProductCustomization,
        ): DbProductCustomizationAdditionalChargeAmount {
            return session.save(
                DbProductCustomizationAdditionalChargeAmount(
                    charge = charge,
                    productCustomizationToken = customization.token,
                ),
            )
        }
    }
}
