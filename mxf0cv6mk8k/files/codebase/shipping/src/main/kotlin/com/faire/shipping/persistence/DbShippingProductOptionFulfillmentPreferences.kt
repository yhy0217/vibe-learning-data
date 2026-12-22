package com.faire.shipping.persistence

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Entity(name = "shipping_product_option_fulfillment_preferences")
@Table(name = "product_option_fulfillment_preferences")
internal class DbShippingProductOptionFulfillmentPreferences internal constructor() :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductOptionFulfillmentPreferencesEvent> {

    @Transient
    override val id: Id<DbShippingProductOptionFulfillmentPreferences> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(name = "product_option_token", nullable = false, updatable = false, unique = true, length = 32)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbShippingProductOptionFulfillmentBarcode::class)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "product_option_token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    @OrderBy("ordering ASC")
    var barcodes: MutableList<DbShippingProductOptionFulfillmentBarcode> = mutableListOf()
        protected set

    override fun sync(event: ProductOptionFulfillmentPreferencesEvent) {
        productOptionToken = event.productOptionToken
        brandToken = event.brandToken
        productToken = event.productToken
    }

    override fun initialize(session: WriteSession, event: ProductOptionFulfillmentPreferencesEvent) = Unit

    override fun syncChildEntities(session: WriteSession, event: ProductOptionFulfillmentPreferencesEvent) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = barcodes.toList(),
            createsAndUpdates = DbShippingProductOptionFulfillmentBarcode.Factory.normalize(event.fulfillmentBarcodes),
            getUniqueIdentifierFromInput = { it.fulfillmentBarcode },
            getUniqueIdentifierFromDbEntity = { it.fulfillmentBarcode },
            createDbEntity = { normalizedBarcode ->
                barcodes.add(
                    DbShippingProductOptionFulfillmentBarcode.Factory.create(
                        session = session,
                        productOptionToken = productOptionToken,
                        brandToken = brandToken,
                        productToken = productToken,
                        normalizedBarcode = normalizedBarcode,
                    ),
                )
            },
            updateDbEntity = { dbBarcode, normalizedBarcode ->
                if (dbBarcode.hasRelevantChanges(normalizedBarcode)) {
                    dbBarcode.sync(normalizedBarcode)
                    session.update(dbBarcode)
                }
            },
            deleteDbEntity = { dbBarcode ->
                session.delete(dbBarcode)
                barcodes.remove(dbBarcode)
            },
        )
        barcodes.sortBy { it.ordering }
    }

    internal fun hasRelevantChanges(event: ProductOptionFulfillmentPreferencesEvent): Boolean {
        return hasBarcodeChanges(DbShippingProductOptionFulfillmentBarcode.Factory.normalize(event.fulfillmentBarcodes))
    }

    private fun hasBarcodeChanges(
        desired: List<DbShippingProductOptionFulfillmentBarcode.NormalizedBarcode>,
    ): Boolean {
        if (barcodes.size != desired.size) return true

        val existingByKey = barcodes.associateBy { it.fulfillmentBarcode }
        return desired.any { normalizedBarcode ->
            val dbCurrent = existingByKey[normalizedBarcode.fulfillmentBarcode] ?: return@any true
            dbCurrent.hasRelevantChanges(normalizedBarcode)
        }
    }
}
