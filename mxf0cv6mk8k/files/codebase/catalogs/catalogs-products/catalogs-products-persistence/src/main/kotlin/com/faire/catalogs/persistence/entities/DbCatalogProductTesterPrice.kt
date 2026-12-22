package com.faire.catalogs.persistence.entities

import com.faire.address.Country
import com.faire.address.toPriceRegion
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductPriceCountryGroup
import com.faire.product.toProductPriceCountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.geo.PriceGeoConstraint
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

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

@YawnEntity
@Entity
@Table(name = "product_tester_prices")
class DbCatalogProductTesterPrice :
    DbTimestampedEntity,
    Wireable<ProductTesterPrice> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductTesterPrice>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var product: DbCatalogProduct
        protected set

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    var country: Country? = null
        protected set

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    var countryGroup: ProductPriceCountryGroup? = null
        protected set

    val geoConstraint: GeoConstraint
        get() = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup?.toCountryGroup())

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var priceRegion: PriceRegion
        protected set

    @Column(nullable = false)
    var amountMinor: Long = 0

    @Column(nullable = true)
    lateinit var currency: CurrencyUnit

    var testerPrice: FaireMoney
        get() = FaireMoney(amountCents = amountMinor, currency = currency.code)
        set(value) {
            amountMinor = value.amountCents!!
            currency = value.currencyUnit()
        }

    @Column
    var deleted: Boolean = false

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

    private constructor(
        dbProduct: DbCatalogProduct,
        priceGeoConstraint: PriceGeoConstraint,
        price: FaireMoney,
    ) : super() {
        this.id = Id.generate()
        this.country = priceGeoConstraint.country?.let { Country.fromIsoCode(it) }
        this.countryGroup = priceGeoConstraint.countryGroup?.toProductPriceCountryGroup()
        this.priceRegion = priceGeoConstraint.toPriceRegion()
        this.amountMinor = checkNotNull(price.amountCents) { "Price should have amountCents not null" }
        this.currency = CurrencyUnit.of(price.currency)
        this.product = dbProduct
        this.productToken = dbProduct.token
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            priceGeoConstraint: PriceGeoConstraint,
            price: FaireMoney,
            dbProduct: DbCatalogProduct,
        ): DbCatalogProductTesterPrice {
            return session.save(
                DbCatalogProductTesterPrice(
                    dbProduct = dbProduct,
                    priceGeoConstraint = priceGeoConstraint,
                    price = price,
                ),
            )
        }
    }

    companion object {
        private fun sync(
            session: WriteSession,
            dbProduct: DbCatalogProduct,
            price: ProductEvent.TesterPrice,
            deleted: Boolean,
        ): DbCatalogProductTesterPrice {
            val country = price.country
            val existingEntity = session.createYawnCriteria(DbCatalogProductTesterPriceTable) { testerPrices ->
                addEq(testerPrices.productToken, dbProduct.token)
                addEqOrIsNull(testerPrices.country, country)
                addEqOrIsNull(testerPrices.countryGroup, price.countryGroup?.toProductPriceCountryGroup())
            }.uniqueResult()
            val dbCatalogProductTesterPrice = existingEntity
                ?: DbCatalogProductTesterPrice(
                    dbProduct = dbProduct,
                    priceGeoConstraint = PriceGeoConstraint(
                        country = country?.iso3166alpha3,
                        countryGroup = price.countryGroup,
                    ),
                    price = price.testerPrice,
                )

            dbCatalogProductTesterPrice.testerPrice = price.testerPrice
            dbCatalogProductTesterPrice.deleted = deleted

            if (existingEntity == null) {
                dbProduct.allTesterPrices.add(session.save(dbCatalogProductTesterPrice))
            } else {
                session.update(dbCatalogProductTesterPrice)
            }
            return dbCatalogProductTesterPrice
        }

        fun syncPrices(
            session: WriteSession,
            dbCatalogProduct: DbCatalogProduct,
            prices: List<ProductEvent.TesterPrice>,
            deletedPrices: List<ProductEvent.TesterPrice>,
        ) {
            val pricesMissingFromUpdate = dbCatalogProduct.allTesterPrices
                .associateBy { it.geoConstraint }
                .toMutableMap()

            for (price in prices) {
                val synced = sync(session, dbCatalogProduct, price, deleted = false)
                pricesMissingFromUpdate.remove(synced.geoConstraint)
            }
            for (price in deletedPrices) {
                val synced = sync(session, dbCatalogProduct, price, deleted = true)
                pricesMissingFromUpdate.remove(synced.geoConstraint)
            }

            if (pricesMissingFromUpdate.isNotEmpty()) {
                logger.warn(
                    "${dbCatalogProduct.token} event was missing tester prices for ${pricesMissingFromUpdate.keys}",
                )
                for (missingPrice in pricesMissingFromUpdate.values) {
                    missingPrice.deleted = true
                    session.update(missingPrice)
                }
            }
        }
    }
}
