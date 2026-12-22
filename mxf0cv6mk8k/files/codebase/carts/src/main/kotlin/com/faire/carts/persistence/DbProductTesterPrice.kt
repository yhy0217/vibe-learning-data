package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.product.ProductPriceCountryGroup
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.geo.GeoConstraint
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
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
internal data class ProductTesterPriceId(
    @Column(name = "product_token")
    var productToken: Token<PRODUCT>,

    @Column(name = "country")
    var country: String,

    @Column(name = "country_group")
    var countryGroup: String,

    @Transient
    override val id: Id<DbProductTesterPrice> = Id.of(0),
) : CompositeId<DbProductTesterPrice>

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "product_tester_prices")
internal class DbProductTesterPrice internal constructor() :
    DbCompositeKeyEntity<ProductTesterPriceId, DbProductTesterPrice>,
    Wireable<ProductTesterPrice>,
    Syncable<ProductEvent.TesterPrice> {

    @EmbeddedId
    override lateinit var cid: ProductTesterPriceId
        protected set

    @Column
    @Version
    var version = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var product: DbProduct

    val country: Country?
        get() = Country.fromIsoCode(cid.country)

    val countryGroup: ProductPriceCountryGroup?
        get() {
            if (cid.countryGroup.isEmpty()) {
                return null
            }

            return ProductPriceCountryGroup.valueOf(cid.countryGroup)
        }

    @Transient
    override val id: Id<DbProductTesterPrice> = Id.of(0)

    @RecomputeCartItemIssuesOnUpdate
    @Column(nullable = false)
    var amountMinor: Long = 0

    @Column(nullable = false)
    lateinit var currency: CurrencyUnit

    @Column
    var sourceVersion: Long = 0

    override fun toWire(wireAdapter: WireAdapter): ProductTesterPrice {
        return ProductTesterPrice(
            geoConstraint = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup?.toCountryGroup()),
            testerPrice = moneyOf(amountMinor, currency),
        )
    }

    override fun sync(session: WriteSession, event: ProductEvent.TesterPrice) {
        sourceVersion = event.version
        amountMinor = event.testerPrice.amountCents
            ?: throw IllegalArgumentException("testerPrice should have amountCents not null")
        currency = event.testerPrice.currencyUnit()
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            product: DbProduct,
            event: ProductEvent.TesterPrice,
        ): DbProductTesterPrice {
            require(event.country != null || event.countryGroup != null)
            val dbTesterPrice = DbProductTesterPrice().apply {
                this.product = product
                cid = ProductTesterPriceId(
                    product.token,
                    event.country?.name ?: "",
                    event.countryGroup?.name ?: "",
                )
                sync(session, event)
            }

            session.save(dbTesterPrice)
            return dbTesterPrice
        }
    }
}
