package com.faire.shop_integration.faire.brand

import com.faire.address.toPriceRegion
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductOption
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

/**
 * This table is replicated asynchronously from the source of truth service by consuming the [ProductOptionEvent].
 * The consuming logic is in [ProductOptionEventConsumer].
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@Entity
@Table(name = "faire_brand_product_option_prices")
@YawnEntity
internal class DbFaireBrandProductOptionPrice : DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandProductOptionPrice>

    @Column
    @Version
    var version: Long = 0

    // This is set to the source version of the associated product_options entity in the source of truth service.
    @Column
    var sourceVersion: Long = 0
        protected set

    @Column(name = "product_option_token")
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var productOption: DbFaireBrandProductOption? = null

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var priceRegion: PriceRegion
        protected set

    @Column(nullable = true)
    var wholesalePriceCents: Long? = null
        protected set

    @Column(nullable = true)
    var retailPriceCents: Long? = null
        protected set

    @Column(nullable = true)
    var currency: CurrencyUnit? = null
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    object Factory {
        fun create(
            session: WriteSession,
            sourceVersion: Long,
            productOptionToken: Token<PRODUCT_OPTION>,
            priceRegion: PriceRegion,
        ): DbFaireBrandProductOptionPrice {
            val dbFaireBrandProductOptionPrice = DbFaireBrandProductOptionPrice().apply {
                this.sourceVersion = sourceVersion
                this.productOptionToken = productOptionToken
                this.priceRegion = priceRegion
            }

            return session.save(dbFaireBrandProductOptionPrice)
        }

        fun update(
            session: WriteSession,
            dbFaireBrandProductOptionPrice: DbFaireBrandProductOptionPrice,
            sourceVersion: Long,
            currencyUnit: CurrencyUnit?,
            retailPriceCents: Long?,
            wholesalePriceCents: Long?,
            deleted: Boolean,
        ): DbFaireBrandProductOptionPrice {
            dbFaireBrandProductOptionPrice.sourceVersion = sourceVersion
            dbFaireBrandProductOptionPrice.currency = currencyUnit
            dbFaireBrandProductOptionPrice.retailPriceCents = retailPriceCents
            dbFaireBrandProductOptionPrice.wholesalePriceCents = wholesalePriceCents
            dbFaireBrandProductOptionPrice.deleted = deleted

            return session.update(dbFaireBrandProductOptionPrice)
        }
    }

    companion object {
        fun create(
            session: WriteSession,
            sourceVersion: Long,
            productOptionToken: Token<PRODUCT_OPTION>,
            priceRegion: PriceRegion,
            currencyUnit: CurrencyUnit?,
            retailPriceCents: Long?,
            wholesalePriceCents: Long?,
            deleted: Boolean,
        ): DbFaireBrandProductOptionPrice {
            val dbPrice = DbFaireBrandProductOptionPrice().apply {
                this.sourceVersion = sourceVersion
                this.productOptionToken = productOptionToken
                this.priceRegion = priceRegion
                this.currency = currencyUnit
                this.retailPriceCents = retailPriceCents
                this.wholesalePriceCents = wholesalePriceCents
                this.deleted = deleted
            }
            return session.save(dbPrice)
        }

        /**
         * Not yet in use — intended to replace [FaireBrandProductOptionPriceSynchronizer] as the
         * canonical price sync path, called from [DbFaireBrandProductOption.syncChildEntities].
         * Kept here as documentation of how to perform the sync using [DbEntityCollectionPersistor].
         */
        fun syncPrices(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            event: ProductOptionEvent,
        ) {
            val allPrices: Map<ProductOption.Price, Boolean> =
                event.prices.associateWith { false } + event.deletedPrices.associateWith { true }

            val existingPrices = session.createYawnCriteria(DbFaireBrandProductOptionPriceTable) { table ->
                addEq(table.productOptionToken, productOptionToken)
            }.set()

            DbEntityCollectionPersistor.updateByUniqueIdentifiers(
                currentDbEntities = existingPrices,
                createsAndUpdates = allPrices.entries,
                getUniqueIdentifierFromInput = {
                    it.key.geoConstraint?.toPriceRegion() ?: PriceRegion.PRICE_REGION_UNKNOWN
                },
                getUniqueIdentifierFromDbEntity = { it.priceRegion },
                createDbEntity = { (price, deleted) ->
                    create(
                        session = session,
                        sourceVersion = event.version,
                        productOptionToken = event.token,
                        priceRegion = price.geoConstraint?.toPriceRegion()
                            ?: PriceRegion.PRICE_REGION_UNKNOWN,
                        currencyUnit = price.retailPrice?.currency?.toCurrencyUnit(),
                        retailPriceCents = price.retailPrice?.amountCents,
                        wholesalePriceCents = price.wholesalePrice?.amountCents,
                        deleted = deleted,
                    )
                },
                updateDbEntity = { dbPrice, (price, deleted) ->
                    dbPrice.sourceVersion = event.version
                    dbPrice.currency = price.retailPrice?.currency?.toCurrencyUnit()
                    dbPrice.retailPriceCents = price.retailPrice?.amountCents
                    dbPrice.wholesalePriceCents = price.wholesalePrice?.amountCents
                    dbPrice.deleted = deleted
                    session.update(dbPrice)
                },
                deleteDbEntity = { dbPrice ->
                    dbPrice.sourceVersion = event.version
                    dbPrice.deleted = true
                    session.update(dbPrice)
                },
            )
        }
    }
}
