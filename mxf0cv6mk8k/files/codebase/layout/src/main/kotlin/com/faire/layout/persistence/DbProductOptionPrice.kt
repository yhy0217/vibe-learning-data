package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.core.protos.getCountry
import com.faire.layout.persistence.DbProductOptionPrice.ProductOptionPriceId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.PricingGeoKey
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.geo.GeoConstraint
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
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
@Table(name = "product_option_prices")
internal class DbProductOptionPrice :
    DbCompositeKeyEntity<ProductOptionPriceId, DbProductOptionPrice>,
    Wireable<Price> {
    @Embeddable
    internal data class ProductOptionPriceId(
        @Column(name = "product_option_token")
        var productOptionToken: Token<PRODUCT_OPTION>,

        @Column(name = "geo_key")
        var geoKey: String,
    ) : CompositeId<DbProductOptionPrice> {
        override val id: Id<DbProductOptionPrice>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: ProductOptionPriceId
        protected set

    @Column
    @Version
    var version: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var productOption: DbProductOption

    @Column(name = "product_token")
    lateinit var productToken: Token<PRODUCT>

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    private var country: Country? = null

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    private var countryGroup: CountryGroup? = null

    val geoKey: String
        get() = cid.geoKey

    val geoConstraint: GeoConstraint
        get() = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup)

    @Column(nullable = true)
    var wholesalePriceCents: Long? = null

    @Column(nullable = true)
    var retailPriceCents: Long? = null

    @Column(nullable = true)
    var currency: CurrencyUnit? = null

    private constructor(
        price: Price,
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
    ) : super() {
        cid = ProductOptionPriceId(
            productOptionToken = productOptionToken,
            geoKey = price.toPricingGeoKey(),
        )
        this.productToken = productToken
        sync(price)
    }

    override fun toWire(wireAdapter: WireAdapter): Price {
        return Price(
            geoConstraint = geoConstraint,
            wholesalePrice = FaireMoney(amountCents = wholesalePriceCents, currency = currency?.code),
            retailPrice = FaireMoney(amountCents = retailPriceCents, currency = currency?.code),
        )
    }

    /**
     * Syncs the entity with the price data.
     * IMPORTANT: When adding new fields to this method, also update hasRelevantChanges() to include the new field.
     */
    internal fun sync(price: Price) {
        this.country = price.geoConstraint?.getCountry()
        this.countryGroup = price.geoConstraint?.countryGroup
        this.currency = price.wholesalePrice?.currencyUnit() ?: price.retailPrice?.currencyUnit()
        this.wholesalePriceCents = price.wholesalePrice?.amountCents
        this.retailPriceCents = price.retailPrice?.amountCents
    }

    /**
     * Checks if the price proto contains changes to fields that we care about.
     * This is used to skip unnecessary database updates when price data hasn't actually changed.
     *
     * IMPORTANT: This method must be kept in sync with sync().
     * When adding new fields to sync(), also add them here.
     */
    internal fun hasRelevantChanges(price: Price): Boolean {
        val priceCountry = price.geoConstraint?.getCountry()
        val priceCountryGroup = price.geoConstraint?.countryGroup
        val priceCurrency = price.wholesalePrice?.currencyUnit() ?: price.retailPrice?.currencyUnit()
        val priceWholesaleCents = price.wholesalePrice?.amountCents
        val priceRetailCents = price.retailPrice?.amountCents

        return country != priceCountry ||
            countryGroup != priceCountryGroup ||
            currency != priceCurrency ||
            wholesalePriceCents != priceWholesaleCents ||
            retailPriceCents != priceRetailCents
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            price: Price,
            productOption: DbProductOption,
        ): DbProductOptionPrice {
            return session.save(
                DbProductOptionPrice(
                    price = price,
                    productOptionToken = productOption.token,
                    productToken = productOption.productToken,
                ),
            )
        }
    }
}

internal fun Price.toPricingGeoKey(): String {
    val gc = geoConstraint
    return PricingGeoKey.of(country = gc?.getCountry(), countryGroup = gc?.countryGroup)
}
