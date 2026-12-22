package com.faire.carts.persistence

import com.faire.brands.invoices.BrandInvoiceEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.ORDER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandInvoice
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@IdClass(DbBrandInvoice.PrimaryKey::class)
@Table(name = "brand_invoices")
internal class DbBrandInvoice :
    DbReplicatedEntity<BrandInvoiceEvent>,
    DbExposedEntity<BRAND_INVOICE> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandInvoice> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_INVOICE>
    }

    @javax.persistence.Id
    override lateinit var token: Token<BRAND_INVOICE>
        protected set

    @Transient
    override val id: Id<DbBrandInvoice> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "cart_token", nullable = false)
    lateinit var cartToken: Token<CART>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandInvoice.State
        protected set

    @Column
    var orderToken: Token<ORDER>? = null
        protected set

    override fun sync(event: BrandInvoiceEvent) {
        token = event.token
        brandToken = event.brandToken
        cartToken = event.cartToken
        orderToken = event.orderToken
        state = event.state
    }

    override fun initialize(session: WriteSession, event: BrandInvoiceEvent) = Unit
}
