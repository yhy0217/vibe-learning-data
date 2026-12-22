package com.faire.product

import com.faire.address.Country
import com.faire.address.toPriceRegion
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductTesterPrice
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

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

@YawnEntity
@Entity(name = "product_tester_prices")
@Table(name = "product_tester_prices")
@TagProductArea(ProductArea.PRODUCTS)
class DbBackendProductTesterPrice internal constructor() :
    DbEntity,
    DbTimestampedEntity(),
    Wireable<ProductTesterPrice> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductTesterPrice>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var product: DbBackendProduct
        protected set

    val productToken: Token<PRODUCT>
        get() = product.token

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

    @Column(nullable = false)
    var amountMinor: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var currency: CurrencyUnit
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    var testerPrice: FaireMoney
        get() = moneyOf(amountMinor, currency)
        set(value) {
            amountMinor = value.amountCents!!
            currency = value.currencyUnit()
        }

    val geoConstraint: GeoConstraint
        get() = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup?.toCountryGroup())

    @Column
    @Version
    var version: Long = 0
        protected set

    override fun parentEntities(): List<DbEntity> = listOf(product)

    override fun toWire(wireAdapter: WireAdapter): ProductTesterPrice {
        return ProductTesterPrice(
            geoConstraint = geoConstraint,
            testerPrice = testerPrice,
        )
    }

    companion object {
        private fun sync(
            session: WriteSession,
            dbProduct: DbBackendProduct,
            price: ProductEvent.TesterPrice,
            deleted: Boolean,
        ): DbBackendProductTesterPrice {
            val country = price.country
            val existingEntity = session.createYawnCriteria(DbBackendProductTesterPriceTable) { testerPrices ->
                addEq(testerPrices.product, dbProduct.id)
                addEqOrIsNull(testerPrices.country, country)
                addEqOrIsNull(testerPrices.countryGroup, price.countryGroup?.toProductPriceCountryGroup())
            }.uniqueResult()
            val dbBackendProductTesterPrice = existingEntity
                ?: DbBackendProductTesterPrice().apply {
                    this.product = dbProduct
                    this.country = country
                    this.countryGroup = price.countryGroup?.toProductPriceCountryGroup()
                    this.priceRegion = this.geoConstraint.toPriceRegion()
                }

            dbBackendProductTesterPrice.testerPrice = price.testerPrice
            dbBackendProductTesterPrice.deleted = deleted

            if (existingEntity == null) {
                dbProduct.allTesterPrices.add(session.save(dbBackendProductTesterPrice))
            } else {
                session.update(dbBackendProductTesterPrice)
            }
            return dbBackendProductTesterPrice
        }

        fun syncPrices(
            session: WriteSession,
            dbProduct: DbBackendProduct,
            prices: List<ProductEvent.TesterPrice>,
            deletedPrices: List<ProductEvent.TesterPrice>,
        ) {
            val pricesMissingFromUpdate = dbProduct.allTesterPrices
                .associateBy { it.geoConstraint }
                .toMutableMap()

            for (price in prices) {
                val synced = sync(session, dbProduct, price, deleted = false)
                pricesMissingFromUpdate.remove(synced.geoConstraint)
            }
            for (price in deletedPrices) {
                val synced = sync(session, dbProduct, price, deleted = true)
                pricesMissingFromUpdate.remove(synced.geoConstraint)
            }

            if (pricesMissingFromUpdate.isNotEmpty()) {
                logger.warn("${dbProduct.token} event was missing tester prices for ${pricesMissingFromUpdate.keys}")
                for (missingPrice in pricesMissingFromUpdate.values) {
                    missingPrice.deleted = true
                    session.update(missingPrice)
                }
            }
        }
    }
}
