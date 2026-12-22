package com.faire.shipping.persistence

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Entity(name = "shipping_product_options")
@Table(name = "product_options")
internal class DbShippingProductOption internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_OPTION>,
    DbReplicatedEntity<ProductOptionEvent> {

    @Transient
    override val id: Id<DbShippingProductOption> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, unique = true, length = 32)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, length = 191)
    lateinit var name: String
        protected set

    @Column(nullable = true, length = 191)
    var brandCode: String? = null
        protected set

    @Column(name = "global_trade_item_number", nullable = true, length = 14)
    var globalTradeItemNumber: String? = null
        protected set

    @Column(nullable = true, length = 32)
    var tariffCode: String? = null
        protected set

    @Column(nullable = true, length = 32)
    var predictedTariffCode: String? = null
        protected set

    @Column(nullable = false)
    var hasTesters: Boolean = false
        protected set

    @Column(nullable = false, length = 100)
    @Enumerated(EnumType.STRING)
    lateinit var lifecycleState: Product.LifecycleState
        protected set

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbShippingProductOptionPrice::class)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    var prices: MutableList<DbShippingProductOptionPrice> = mutableListOf()
        protected set

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbShippingProductOptionVariation::class)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    @OrderBy("ordering ASC")
    var variations: MutableList<DbShippingProductOptionVariation> = mutableListOf()
        protected set

    override fun sync(event: ProductOptionEvent) {
        token = event.token
        productToken = event.productToken
        brandToken = event.brandToken
        name = event.name
        brandCode = event.brandCode
        globalTradeItemNumber = event.globalTradeItemNumber?.code
        tariffCode = event.tariffCode
        predictedTariffCode = event.predictedTariffCode
        hasTesters = event.hasTesters == true
        lifecycleState = event.lifecycleState
    }

    override fun initialize(session: WriteSession, event: ProductOptionEvent) = Unit

    override fun syncChildEntities(session: WriteSession, event: ProductOptionEvent) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = prices.toList(),
            createsAndUpdates = DbShippingProductOptionPrice.Factory.normalize(event.prices),
            getUniqueIdentifierFromInput = { it.geoKey },
            getUniqueIdentifierFromDbEntity = { it.geoKey },
            createDbEntity = { normalizedPrice ->
                prices.add(
                    DbShippingProductOptionPrice.Factory.create(
                        session = session,
                        productOptionToken = token,
                        brandToken = brandToken,
                        productToken = productToken,
                        normalizedPrice = normalizedPrice,
                    ),
                )
            },
            updateDbEntity = { dbPrice, normalizedPrice ->
                if (dbPrice.hasRelevantChanges(normalizedPrice)) {
                    dbPrice.sync(normalizedPrice)
                    session.update(dbPrice)
                }
            },
            deleteDbEntity = { dbPrice ->
                session.delete(dbPrice)
                prices.remove(dbPrice)
            },
        )

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = variations.toList(),
            createsAndUpdates = DbShippingProductOptionVariation.Factory.normalize(event.productVariations),
            getUniqueIdentifierFromInput = { it.key },
            getUniqueIdentifierFromDbEntity = { it.name to it.value },
            createDbEntity = { normalizedVariation ->
                variations.add(
                    DbShippingProductOptionVariation.Factory.create(
                        session = session,
                        productOptionToken = token,
                        brandToken = brandToken,
                        productToken = productToken,
                        normalizedVariation = normalizedVariation,
                    ),
                )
            },
            updateDbEntity = { dbVariation, normalizedVariation ->
                if (dbVariation.hasRelevantChanges(normalizedVariation)) {
                    dbVariation.sync(normalizedVariation)
                    session.update(dbVariation)
                }
            },
            deleteDbEntity = { dbVariation ->
                session.delete(dbVariation)
                variations.remove(dbVariation)
            },
        )
        variations.sortBy { it.ordering }
    }

    private fun hasParentFieldChanges(event: ProductOptionEvent): Boolean {
        return name != event.name ||
            brandCode != event.brandCode ||
            globalTradeItemNumber != event.globalTradeItemNumber?.code ||
            tariffCode != event.tariffCode ||
            predictedTariffCode != event.predictedTariffCode ||
            hasTesters != (event.hasTesters == true) ||
            lifecycleState != event.lifecycleState
    }

    internal fun hasRelevantChanges(event: ProductOptionEvent): Boolean {
        return hasParentFieldChanges(event) ||
            hasPriceChanges(DbShippingProductOptionPrice.Factory.normalize(event.prices)) ||
            hasVariationChanges(DbShippingProductOptionVariation.Factory.normalize(event.productVariations))
    }

    private fun hasPriceChanges(
        desired: List<DbShippingProductOptionPrice.NormalizedPrice>,
    ): Boolean {
        if (prices.size != desired.size) return true

        val existingByKey = prices.associateBy { it.geoKey }
        return desired.any { normalizedPrice ->
            val dbCurrent = existingByKey[normalizedPrice.geoKey] ?: return@any true
            dbCurrent.hasRelevantChanges(normalizedPrice)
        }
    }

    private fun hasVariationChanges(
        desired: List<DbShippingProductOptionVariation.NormalizedVariation>,
    ): Boolean {
        if (variations.size != desired.size) return true

        val existingByKey = variations.associateBy { it.name to it.value }
        return desired.any { normalizedVariation ->
            val dbCurrent = existingByKey[normalizedVariation.key] ?: return@any true
            dbCurrent.hasRelevantChanges(normalizedVariation)
        }
    }
}
