package com.faire.catalogs.persistence.entities

import com.faire.address.Country
import com.faire.address.toGeoConstraint
import com.faire.address.toPriceGeoConstraint
import com.faire.address.toPriceRegion
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.core.protos.getPriceGeoConstraintOrNull
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbEntityWithProductOptionToken
import com.faire.product.DbEntityWithProductToken
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.proto.data.ProductOption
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

@YawnEntity
@Entity
@Table(name = "product_option_prices")
@LoggedEntity
@ProductChangeHistoryLoggedEntity
class DbCatalogProductOptionPrice :
    DbTimestampedEntity,
    DbEntityWithProductToken,
    DbEntityWithProductOptionToken,
    Wireable<ProductOption.Price> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductOptionPrice>
        protected set

    override val associatedProductToken: Token<TokenType.PRODUCT>
        get() = productOption.productToken

    override val associatedProductOptionToken: Token<TokenType.PRODUCT_OPTION>
        get() = productOption.token

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = true, updatable = false, nullable = false)
    lateinit var productOption: DbCatalogProductOption
        protected set

    @Column(insertable = true, updatable = false)
    private lateinit var productOptionId: Id<DbCatalogProductOption>

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    @Deprecated("read from priceRegion")
    private var country: Country? = null

    @Column(updatable = false, nullable = true)
    @Enumerated(value = EnumType.STRING)
    @Deprecated("read from priceRegion")
    private var countryGroup: CountryGroup? = null

    @Deprecated("Use priceGeoConstraint")
    val geoConstraint: GeoConstraint
        get() = priceRegion.toGeoConstraint()

    val priceGeoConstraint: PriceGeoConstraint
        get() = priceRegion.toPriceGeoConstraint()

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var priceRegion: PriceRegion
        protected set

    @ProductChangeHistoryLoggedEntity.Field(fieldType = WHOLESALE_PRICE)
    @Column(nullable = true)
    var wholesalePriceCents: Long? = null
        protected set

    @ProductChangeHistoryLoggedEntity.Field(fieldType = RETAIL_PRICE)
    @Column(nullable = true)
    var retailPriceCents: Long? = null
        protected set

    @Column(nullable = true)
    var currency: CurrencyUnit? = null
        protected set

    val wholesalePrice: FaireMoney?
        get() = FaireMoney(amountCents = wholesalePriceCents, currency = currency?.code)

    val retailPrice: FaireMoney?
        get() = FaireMoney(amountCents = retailPriceCents, currency = currency?.code)

    @Column
    var deleted: Boolean = false

    @Column
    @Version
    var version: Long = 0
        protected set

    fun updateAndActivate(
        wholesalePriceMinor: Long,
        retailPriceMinor: Long,
        currency: CurrencyUnit,
    ): DbCatalogProductOptionPrice {
        wholesalePriceCents = wholesalePriceMinor
        retailPriceCents = retailPriceMinor
        this.currency = currency

        deleted = false
        return this
    }

    override fun parentEntities(): List<DbEntity> = listOf(productOption)

    override fun toWire(wireAdapter: WireAdapter): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = priceRegion.toGeoConstraint(),
            wholesalePrice = wholesalePrice,
            retailPrice = retailPrice,
        )
    }

    private constructor(
        dbProductOption: DbCatalogProductOption,
        priceGeoConstraint: PriceGeoConstraint,
        wholesalePriceMinor: Long,
        retailPriceMinor: Long,
        currency: CurrencyUnit,
    ) : super() {
        this.id = Id.generate()
        this.productOption = dbProductOption
        this.productOptionId = dbProductOption.id
        this.country = priceGeoConstraint.country?.let { Country.fromIsoCode(it) }
        this.countryGroup = priceGeoConstraint.countryGroup
        this.priceRegion = priceGeoConstraint.toPriceRegion()
        updateAndActivate(
            wholesalePriceMinor = wholesalePriceMinor,
            retailPriceMinor = retailPriceMinor,
            currency = currency,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            dbProductOption: DbCatalogProductOption,
            priceGeoConstraint: PriceGeoConstraint,
            wholesalePriceMinor: Long,
            retailPriceMinor: Long,
            currency: CurrencyUnit,
        ): DbCatalogProductOptionPrice {
            return session.save(
                DbCatalogProductOptionPrice(
                    dbProductOption = dbProductOption,
                    priceGeoConstraint = priceGeoConstraint,
                    wholesalePriceMinor = wholesalePriceMinor,
                    retailPriceMinor = retailPriceMinor,
                    currency = currency,
                ),
            )
        }
    }

    companion object {
        private fun sync(
            session: WriteSession,
            dbProductOption: DbCatalogProductOption,
            price: ProductOption.Price,
            deleted: Boolean,
        ): DbCatalogProductOptionPrice {
            require(price.wholesalePrice != null && price.wholesalePrice?.currency == price.retailPrice?.currency) {
                "Wholesale and retail prices must have the same currency"
            }

            val country = price.geoConstraint?.country?.let { Country.fromIsoCode(it) }
            val existingEntity = session.createYawnCriteria(DbCatalogProductOptionPriceTable) { prices ->
                addEq(prices.productOption, dbProductOption.token)
                addEqOrIsNull(prices.country, country)
                addEqOrIsNull(prices.countryGroup, price.geoConstraint?.countryGroup)
            }.uniqueResult()

            val dbCatalogProductOptionPrice = existingEntity
                ?: DbCatalogProductOptionPrice(
                    dbProductOption = dbProductOption,
                    priceGeoConstraint = price.geoConstraint?.toPriceGeoConstraint() ?: PriceGeoConstraint(),
                    // Default values, reset below
                    wholesalePriceMinor = price.wholesalePrice!!.amountCents!!,
                    retailPriceMinor = price.retailPrice!!.amountCents!!,
                    currency = price.retailPrice!!.currencyUnit(),
                )

            dbCatalogProductOptionPrice.retailPriceCents = price.retailPrice?.amountCents
            dbCatalogProductOptionPrice.currency = price.retailPrice?.currency?.toCurrencyUnit()
            dbCatalogProductOptionPrice.wholesalePriceCents = price.wholesalePrice?.amountCents
            dbCatalogProductOptionPrice.deleted = deleted

            if (existingEntity == null) {
                dbProductOption.pricesIncludingDeleted.add(session.save(dbCatalogProductOptionPrice))
            } else {
                session.update(dbCatalogProductOptionPrice)
            }
            return dbCatalogProductOptionPrice
        }

        fun syncPrices(
            session: WriteSession,
            dbCatalogProductOption: DbCatalogProductOption,
            prices: List<ProductOption.Price>,
            deletedPrices: List<ProductOption.Price>,
        ) {
            val pricesMissingFromUpdate = dbCatalogProductOption.pricesIncludingDeleted
                .associateBy { it.priceGeoConstraint }
                .toMutableMap()

            for (price in prices) {
                pricesMissingFromUpdate.remove(price.getPriceGeoConstraintOrNull())
                sync(session, dbCatalogProductOption, price, deleted = false)
            }
            for (price in deletedPrices) {
                pricesMissingFromUpdate.remove(price.getPriceGeoConstraintOrNull())
                sync(session, dbCatalogProductOption, price, deleted = true)
            }
        }
    }
}
