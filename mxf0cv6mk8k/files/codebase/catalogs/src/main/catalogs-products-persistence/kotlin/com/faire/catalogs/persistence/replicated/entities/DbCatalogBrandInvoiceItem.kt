package com.faire.catalogs.persistence.replicated.entities

import com.faire.brands.invoices.BrandInvoiceItemEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.TokenType.BRAND_INVOICE_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.BRAND_INVOICES)
@YawnEntity
@Entity
@Table(name = "brand_invoice_items")
class DbCatalogBrandInvoiceItem :
    DbExposedEntity<BRAND_INVOICE_ITEM>,
    DbReplicatedEntity<BrandInvoiceItemEvent>,
    SerializableForHibernateBugHHH7668 {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogBrandInvoiceItem>
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_INVOICE_ITEM>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "brand_invoice_token")
    lateinit var brandInvoiceToken: Token<BRAND_INVOICE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_invoice_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brandInvoice: DbCatalogBrandInvoice

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column
    var quantity: Long = 0
        protected set

    override fun sync(event: BrandInvoiceItemEvent) {
        token = event.token
        brandInvoiceToken = event.brandInvoiceToken
        productToken = event.productToken
        productOptionToken = event.productOptionToken
        quantity = event.quantity
    }

    override fun initialize(session: WriteSession, event: BrandInvoiceItemEvent) {
        id = Id.generate()
    }
}
