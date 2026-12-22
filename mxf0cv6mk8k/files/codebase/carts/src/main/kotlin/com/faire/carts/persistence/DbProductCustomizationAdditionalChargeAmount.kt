package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.moneyOf
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductPriceCountryGroup
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.geo.GeoConstraint
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class ProductCustomizationAdditionalChargeAmountId(
    @Column(name = "product_customization_token")
    var productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,

    @Column(name = "country")
    var country: String,

    @Column(name = "country_group")
    var countryGroup: String,

    @Transient
    override val id: Id<DbProductCustomizationAdditionalChargeAmount> = Id.of(0),
) : CompositeId<DbProductCustomizationAdditionalChargeAmount>

@YawnEntity
@Entity
@Table(name = "product_customization_additional_charge_amounts")
internal class DbProductCustomizationAdditionalChargeAmount :
    DbEntity,
    Syncable<ProductCustomizationAdditionalCharge>,
    Wireable<ProductCustomizationAdditionalCharge>,
    DbCompositeKeyEntity<ProductCustomizationAdditionalChargeAmountId, DbProductCustomizationAdditionalChargeAmount> {

    @EmbeddedId
    override lateinit var cid: ProductCustomizationAdditionalChargeAmountId
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var productCustomization: DbProductCustomization
        protected set

    @Column
    @Version
    var version = 0

    val country: Country?
        get() = Country.fromIsoCode(cid.country)

    val countryGroup: ProductPriceCountryGroup?
        get() {
            if (cid.countryGroup.isEmpty()) {
                return null
            }
            return ProductPriceCountryGroup.valueOf(cid.countryGroup)
        }

    @Column(name = "price_cents", nullable = false)
    @RecomputeCartItemIssuesOnUpdate
    var amountMinor: Long = 0

    @Column(nullable = false)
    lateinit var currency: CurrencyUnit

    @Column(nullable = false)
    @RecomputeCartItemIssuesOnUpdate
    var deleted: Boolean = false

    @Column
    lateinit var createdAt: DateTime

    override fun toWire(wireAdapter: WireAdapter): ProductCustomizationAdditionalCharge {
        return ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraint(
                country = country?.iso3166alpha3,
                countryGroup = countryGroup?.toCountryGroup(),
            ),
            additionalCharge = moneyOf(amountMinor, currency),
        )
    }

    override fun sync(session: WriteSession, event: ProductCustomizationAdditionalCharge) {
        val price = event.additionalCharge!!

        amountMinor = price.amountCents!!
        currency = CurrencyUnit.of(price.currency)
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            dbProductCustomization: DbProductCustomization,
            charge: ProductCustomizationAdditionalCharge,
        ): DbProductCustomizationAdditionalChargeAmount {
            val geoConstraint = charge.geoConstraint!!
            val dbProductCustomizationAdditionalChargeAmount = DbProductCustomizationAdditionalChargeAmount().apply {
                cid = ProductCustomizationAdditionalChargeAmountId(
                    productCustomizationToken = dbProductCustomization.token,
                    country = geoConstraint.country?.name ?: "",
                    countryGroup = geoConstraint.countryGroup?.name ?: "",
                )
                productCustomization = dbProductCustomization
                sync(session, charge)
            }

            session.save(dbProductCustomizationAdditionalChargeAmount)
            return dbProductCustomizationAdditionalChargeAmount
        }
    }
}
