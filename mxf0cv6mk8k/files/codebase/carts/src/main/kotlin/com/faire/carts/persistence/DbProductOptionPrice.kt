package com.faire.carts.persistence

import com.faire.address.toGeoConstraint
import com.faire.address.toPriceGeoConstraint
import com.faire.address.toPriceRegion
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.protos.getPriceGeoConstraint
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.product.PriceRegion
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
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class ProductOptionPriceId(
    @Column(name = "product_option_token")
    var productOptionToken: Token<PRODUCT_OPTION>,

    @Column(name = "price_region")
    @Enumerated(EnumType.STRING)
    var priceRegion: PriceRegion,

    @Transient
    override val id: Id<DbProductOptionPrice> = Id.of(0),
) : CompositeId<DbProductOptionPrice>

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "product_option_prices")
internal class DbProductOptionPrice internal constructor() :
    DbCompositeKeyEntity<ProductOptionPriceId, DbProductOptionPrice>,
    Syncable<ProductOption.Price>,
    Wireable<ProductOption.Price> {

    @EmbeddedId
    override lateinit var cid: ProductOptionPriceId
        protected set

    @Column
    @Version
    var version: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var productOption: DbProductOption

    @Column(name = "country")
    private lateinit var country: String

    @Column(name = "country_group")
    private var countryGroup: Int = 0

    val priceRegion: PriceRegion
        get() = cid.priceRegion

    @Transient
    override val id: Id<DbProductOptionPrice> = Id.of(0)

    val geoConstraint: GeoConstraint
        get() = priceRegion.toPriceGeoConstraint().toGeoConstraint()

    @RecomputeCartItemIssuesOnUpdate
    @Column(nullable = true)
    var wholesalePriceCents: Long? = null

    val wholesalePrice: FaireMoney?
        get() = wholesalePriceCents?.let { moneyOf(it, currency ?: CurrencyUnit.USD) }

    @Column(nullable = true)
    var retailPriceCents: Long? = null

    val retailPrice: FaireMoney?
        get() = retailPriceCents?.let { moneyOf(it, currency ?: CurrencyUnit.USD) }

    @Column(nullable = true)
    var currency: CurrencyUnit? = null

    override fun toWire(wireAdapter: WireAdapter): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = geoConstraint,
            wholesalePrice = FaireMoney(amountCents = wholesalePriceCents, currency = currency?.code),
            retailPrice = FaireMoney(amountCents = retailPriceCents, currency = currency?.code),
        )
    }

    override fun sync(session: WriteSession, event: ProductOption.Price) {
        currency = event.wholesalePrice?.currencyUnit() ?: event.retailPrice?.currencyUnit()
        wholesalePriceCents = event.wholesalePrice?.amountCents
        retailPriceCents = event.retailPrice?.amountCents
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            productOption: DbProductOption,
            price: ProductOption.Price,
        ): DbProductOptionPrice {
            require(price.geoConstraint?.country != null || price.geoConstraint?.countryGroup != null)
            val dbProductOptionPrice = DbProductOptionPrice().apply {
                this.productOption = productOption
                this.country = price.getPriceGeoConstraint().country?.name ?: ""
                this.countryGroup = price.getPriceGeoConstraint().countryGroup?.value ?: 0
                cid = ProductOptionPriceId(
                    productOptionToken = productOption.token,
                    priceRegion = price.getPriceGeoConstraint().toPriceRegion(),
                )

                this.sync(session, price)
            }

            session.save(dbProductOptionPrice)
            return dbProductOptionPrice
        }
    }
}
