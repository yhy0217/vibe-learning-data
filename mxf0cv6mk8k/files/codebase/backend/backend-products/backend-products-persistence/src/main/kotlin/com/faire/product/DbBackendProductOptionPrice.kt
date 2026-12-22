// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.address.Country
import com.faire.address.toGeoConstraint
import com.faire.address.toPriceGeoConstraint
import com.faire.address.toPriceRegion
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ProductOptionPriceWireable
import com.faire.core.protos.getPriceGeoConstraintOrNull
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.geo.PriceGeoConstraint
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
@Entity(name = "product_option_prices")
@Table(name = "product_option_prices")
@LoggedEntity
class DbBackendProductOptionPrice :
    DbTimestampedEntity(),
    DbEntity,
    ProductOptionPriceWireable {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductOptionPrice>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var productOption: DbBackendProductOption
        protected set

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    @Deprecated("read from priceRegion")
    private var country: Country? = null

    @Column(updatable = true, nullable = true)
    @Enumerated(value = EnumType.STRING)
    @Deprecated("read from priceRegion")
    private var countryGroup: CountryGroup? = null

    @Column
    @Enumerated(value = EnumType.STRING)
    override lateinit var priceRegion: PriceRegion
        internal set

    @Deprecated("Use priceGeoConstraint")
    val geoConstraint: GeoConstraint
        get() = priceRegion.toGeoConstraint()

    val priceGeoConstraint: PriceGeoConstraint
        get() = priceRegion.toPriceGeoConstraint()

    @Column(nullable = true)
    override var wholesalePriceCents: Long? = null
        internal set

    val wholesalePrice: FaireMoney?
        get() = wholesalePriceCents?.let { moneyOf(it, currency ?: CurrencyUnit.USD) }

    @Column(nullable = true)
    override var retailPriceCents: Long? = null
        internal set

    val retailPrice: FaireMoney?
        get() = retailPriceCents?.let { moneyOf(it, currency ?: CurrencyUnit.USD) }

    @Column(nullable = true)
    override var currency: CurrencyUnit? = null
        internal set

    @Column
    var deleted: Boolean = false
        internal set

    @Column
    @Version
    var version: Long = 0
        protected set

    override fun parentEntities(): List<DbEntity> = listOf(productOption)

    companion object {
        private fun sync(
            session: WriteSession,
            dbProductOption: DbBackendProductOption,
            price: ProductOption.Price,
            deleted: Boolean,
        ): DbBackendProductOptionPrice {
            val country = price.geoConstraint?.country?.let { Country.fromIsoCode(it) }
            val existingEntity = session.createYawnCriteria(DbBackendProductOptionPriceTable) { prices ->
                addEq(prices.productOption, dbProductOption.id)
                addEqOrIsNull(prices.country, country)
                addEqOrIsNull(prices.countryGroup, price.geoConstraint?.countryGroup)
            }.uniqueResult()
            val dbBackendProductOptionPrice = existingEntity
                ?: DbBackendProductOptionPrice().apply {
                    this.productOption = dbProductOption
                    this.country = country
                    this.countryGroup = price.geoConstraint?.countryGroup
                    this.priceRegion = price.geoConstraint?.toPriceRegion() ?: PriceRegion.PRICE_REGION_UNKNOWN
                }

            require(price.wholesalePrice?.currency == price.retailPrice?.currency) {
                "Wholesale and retail prices must have the same currency"
            }
            // currency field is shared between retail and wholesale price.
            dbBackendProductOptionPrice.currency = price.retailPrice?.currency?.toCurrencyUnit()
            dbBackendProductOptionPrice.retailPriceCents = price.retailPrice?.amountCents
            dbBackendProductOptionPrice.wholesalePriceCents = price.wholesalePrice?.amountCents
            dbBackendProductOptionPrice.deleted = deleted

            if (existingEntity == null) {
                dbProductOption.addPriceForSync(session.save(dbBackendProductOptionPrice))
            } else {
                session.update(dbBackendProductOptionPrice)
            }
            return dbBackendProductOptionPrice
        }

        internal fun syncPrices(
            session: WriteSession,
            dbBackendProductOption: DbBackendProductOption,
            prices: List<Price>,
            deletedPrices: List<Price>,
        ) {
            val pricesMissingFromUpdate = dbBackendProductOption.pricesIncludingDeleted
                .associateBy { it.priceGeoConstraint }
                .toMutableMap()

            for (price in prices) {
                pricesMissingFromUpdate.remove(price.getPriceGeoConstraintOrNull())
                sync(session, dbBackendProductOption, price, deleted = false)
            }
            for (price in deletedPrices) {
                pricesMissingFromUpdate.remove(price.getPriceGeoConstraintOrNull())
                sync(session, dbBackendProductOption, price, deleted = true)
            }
        }
    }
}
