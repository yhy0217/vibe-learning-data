package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.layout.persistence.DbProductTesterPrice.ProductTesterPriceId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.PricingGeoKey
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductTesterPrice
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
@Table(name = "product_tester_prices")
internal class DbProductTesterPrice :
    DbCompositeKeyEntity<ProductTesterPriceId, DbProductTesterPrice>,
    Wireable<ProductTesterPrice> {
    @Embeddable
    internal data class ProductTesterPriceId(
        @Column(name = "product_token")
        var productToken: Token<PRODUCT>,

        @Column(name = "geo_key")
        var geoKey: String,
    ) : CompositeId<DbProductTesterPrice> {
        override val id: Id<DbProductTesterPrice>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: ProductTesterPriceId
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

    @Column(nullable = false)
    var amountCents: Long = 0

    @Column(nullable = false)
    lateinit var currency: CurrencyUnit

    val geoKey: String
        get() = cid.geoKey

    val geoConstraint: GeoConstraint
        get() = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup)

    private constructor(price: ProductEvent.TesterPrice, productToken: Token<PRODUCT>) : super() {
        cid = ProductTesterPriceId(
            productToken = productToken,
            geoKey = PricingGeoKey.of(price.country, price.countryGroup),
        )
        sync(price)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductTesterPrice {
        return ProductTesterPrice(
            geoConstraint = geoConstraint,
            testerPrice = FaireMoney(amountCents = amountCents, currency = currency.code),
        )
    }

    internal fun sync(price: ProductEvent.TesterPrice) {
        country = price.country
        countryGroup = price.countryGroup
        amountCents = requireNotNull(price.testerPrice.amountCents)
        currency = requireNotNull(price.testerPrice.currencyUnit())
    }

    internal fun hasRelevantChanges(price: ProductEvent.TesterPrice): Boolean {
        return country != price.country ||
            countryGroup != price.countryGroup ||
            amountCents != price.testerPrice.amountCents ||
            currency != price.testerPrice.currencyUnit()
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            price: ProductEvent.TesterPrice,
            product: DbProduct,
        ): DbProductTesterPrice {
            return session.save(DbProductTesterPrice(price = price, productToken = product.token))
        }
    }
}
