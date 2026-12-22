package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.events.OrderItemEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.OrderItem
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "order_items")
internal class DbOrderItem :
    DbReplicatedEntity<OrderItemEvent>,
    DbExposedEntity<ORDER_ITEM> {
    @Transient
    override val id: Id<DbOrderItem> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<ORDER_ITEM>
        protected set

    @Column(name = "brand_order_token")
    var brandOrderToken: Token<BRAND_ORDER>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_token", referencedColumnName = "token", insertable = false, updatable = false)
    var order: DbOrder? = null

    @Column(name = "order_token")
    var orderToken: Token<ORDER>? = null

    @Column(name = "product_token", updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>

    @Column(name = "product_option_token")
    var productOptionToken: Token<PRODUCT_OPTION>? = null

    @Column(name = "product_collection_token")
    var productCollectionToken: Token<PREPACK>? = null

    @Column
    var quantity: Long? = null

    @Column
    @Enumerated(EnumType.STRING)
    var state: OrderItem.State? = null

    @Column
    @Enumerated(EnumType.STRING)
    var type: OrderItem.Type? = null

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    override fun initialize(session: WriteSession, event: OrderItemEvent) = Unit

    override fun sync(event: OrderItemEvent) {
        this.token = event.token
        this.brandOrderToken = event.brandOrderToken
        this.orderToken = event.orderToken ?: this.orderToken
        this.productToken = event.productToken
        this.productOptionToken = event.productOptionToken
        this.productCollectionToken = event.productCollectionToken
        this.quantity = event.quantity
        this.state = event.state
        this.type = event.type
        this.sourceVersion = event.version
    }
}
