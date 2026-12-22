package com.faire.catalogs.persistence.fulfillment.entities

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_option_fulfillment_barcodes")
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbCatalogProductOptionFulfillmentBarcode : DbTimestampedEntity, ChildEntity {

    @javax.persistence.Id
    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbCatalogProductOptionFulfillmentBarcode>
        protected set

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "product_option_token", nullable = false, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", insertable = false, updatable = false)
    var productOption: DbCatalogProductOption? = null
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", insertable = false, updatable = false)
    var fulfillmentPreferences: DbCatalogProductOptionFulfillmentPreferences? = null
        protected set

    @Column(name = "fulfillment_barcode", nullable = false, updatable = false)
    lateinit var fulfillmentBarcode: String
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    override fun parentEntities(): List<DbEntity> {
        return listOfNotNull(fulfillmentPreferences)
    }

    private constructor(
        fulfillmentPreferences: DbCatalogProductOptionFulfillmentPreferences,
        fulfillmentBarcode: String,
    ) : super() {
        this.id = Id.generate()
        this.productOptionToken = fulfillmentPreferences.productOptionToken
        this.brandToken = fulfillmentPreferences.brandToken
        this.fulfillmentPreferences = fulfillmentPreferences
        this.fulfillmentBarcode = fulfillmentBarcode
    }

    @Singleton
    class Factory @Inject constructor() {
        private fun create(
            session: WriteSession,
            fulfillmentPreferences: DbCatalogProductOptionFulfillmentPreferences,
            fulfillmentBarcode: String,
        ): DbCatalogProductOptionFulfillmentBarcode {
            return session.save(DbCatalogProductOptionFulfillmentBarcode(fulfillmentPreferences, fulfillmentBarcode))
        }

        fun createOrUpdate(
            session: WriteSession,
            fulfillmentPreferences: DbCatalogProductOptionFulfillmentPreferences,
            fulfillmentBarcodes: List<String>,
            currentFulfillmentBarcodes: List<DbCatalogProductOptionFulfillmentBarcode>,
        ): List<DbCatalogProductOptionFulfillmentBarcode> {
            val productOptionToken = fulfillmentPreferences.productOptionToken
            val brandToken = fulfillmentPreferences.brandToken
            require(currentFulfillmentBarcodes.all { it.productOptionToken == productOptionToken }) {
                "current fulfillment barcodes belong to " +
                    "${currentFulfillmentBarcodes.map { it.productOptionToken }}, not $productOptionToken"
            }
            require(currentFulfillmentBarcodes.all { it.brandToken == brandToken }) {
                "current fulfillment barcodes belong to brand " +
                    "${currentFulfillmentBarcodes.map { it.brandToken }}, not $brandToken"
            }

            val dbBarcodesByValue = currentFulfillmentBarcodes.associateBy { it.fulfillmentBarcode }

            for (dbBarcode in currentFulfillmentBarcodes) {
                if (dbBarcode.fulfillmentBarcode !in fulfillmentBarcodes) {
                    session.delete(dbBarcode)
                }
            }

            return fulfillmentBarcodes.distinct().map { barcode ->
                dbBarcodesByValue[barcode] ?: create(
                    session = session,
                    fulfillmentPreferences = fulfillmentPreferences,
                    fulfillmentBarcode = barcode,
                )
            }
        }
    }
}
