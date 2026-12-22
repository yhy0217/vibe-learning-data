package com.faire.catalogs.persistence.replicated.entities

import com.faire.brands.invoices.BrandInvoiceEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.TokenType.ORDER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandInvoice
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_invoices")
class DbCatalogBrandInvoice :
    DbExposedEntity<BRAND_INVOICE>,
    DbReplicatedEntity<BrandInvoiceEvent>,
    SerializableForHibernateBugHHH7668 {

    @Column(nullable = false, updatable = false)
    override lateinit var id: Id<DbCatalogBrandInvoice>
        protected set

    @javax.persistence.Id
    override lateinit var token: Token<BRAND_INVOICE>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var orderToken: Token<ORDER>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandInvoice.State
        protected set

    override fun sync(event: BrandInvoiceEvent) {
        token = event.token
        orderToken = event.orderToken
        state = event.state
    }

    override fun initialize(session: WriteSession, event: BrandInvoiceEvent) {
        id = Id.generate()
    }

    companion object {
        val TERMINAL_STATES: Set<BrandInvoice.State> = setOf(
            BrandInvoice.State.DELETED,
            BrandInvoice.State.DECLINED,
            BrandInvoice.State.ACCEPTED,
        )
    }
}
