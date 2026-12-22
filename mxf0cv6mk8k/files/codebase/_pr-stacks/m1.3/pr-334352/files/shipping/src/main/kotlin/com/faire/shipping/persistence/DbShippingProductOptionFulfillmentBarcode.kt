package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentBarcode.ShippingProductOptionFulfillmentBarcodeId
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Entity(name = "shipping_product_option_fulfillment_barcodes")
@Table(name = "product_option_fulfillment_barcodes")
internal class DbShippingProductOptionFulfillmentBarcode :
    DbTimestampedEntity,
    DbCompositeKeyEntity<ShippingProductOptionFulfillmentBarcodeId, DbShippingProductOptionFulfillmentBarcode> {

    @Embeddable
    internal data class ShippingProductOptionFulfillmentBarcodeId(
        @Column(name = "product_option_token", nullable = false, updatable = false, length = 32)
        var productOptionToken: Token<PRODUCT_OPTION>,

        @Column(name = "fulfillment_barcode", nullable = false, updatable = false, length = 128)
        var fulfillmentBarcode: String,
    ) : CompositeId<DbShippingProductOptionFulfillmentBarcode> {
        override val id: Id<DbShippingProductOptionFulfillmentBarcode>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: ShippingProductOptionFulfillmentBarcodeId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    var ordering: Int = 0
        protected set

    val productOptionToken: Token<PRODUCT_OPTION>
        get() = cid.productOptionToken

    val fulfillmentBarcode: String
        get() = cid.fulfillmentBarcode

    private constructor(
        preferences: DbShippingProductOptionFulfillmentPreferences,
        fulfillmentBarcode: String,
        ordering: Int,
    ) : super() {
        cid = ShippingProductOptionFulfillmentBarcodeId(
            productOptionToken = preferences.productOptionToken,
            fulfillmentBarcode = fulfillmentBarcode,
        )
        brandToken = preferences.brandToken
        productToken = preferences.productToken
        sync(ordering)
    }

    internal fun sync(ordering: Int) {
        this.ordering = ordering
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            preferences: DbShippingProductOptionFulfillmentPreferences,
            fulfillmentBarcode: String,
            ordering: Int,
        ): DbShippingProductOptionFulfillmentBarcode {
            return session.save(
                DbShippingProductOptionFulfillmentBarcode(
                    preferences = preferences,
                    fulfillmentBarcode = fulfillmentBarcode,
                    ordering = ordering,
                ),
            )
        }
    }
}
