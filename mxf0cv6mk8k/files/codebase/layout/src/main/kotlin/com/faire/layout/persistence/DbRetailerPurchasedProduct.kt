package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbRetailerPurchasedProduct.RetailerPurchasedProductId
import com.faire.orders.DbReplicatedRetailerPurchasedProduct
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.orders.events.OrderItemEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.proto.data.OrderItem
import com.faire.proto.data.OrderItem.State.DELIVERED
import com.faire.proto.data.OrderItem.State.WAITING_ON_ORDER
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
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
@Table(name = "retailer_purchased_products")
internal class DbRetailerPurchasedProduct() :
    DbCompositeKeyEntity<RetailerPurchasedProductId, DbRetailerPurchasedProduct>,
    DbReplicatedRetailerPurchasedProduct {
    @Embeddable
    data class RetailerPurchasedProductId(
        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "product_token", updatable = false, nullable = false)
        var productToken: Token<PRODUCT>,
    ) : CompositeId<DbRetailerPurchasedProduct> {
        override val id: Id<DbRetailerPurchasedProduct>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerPurchasedProductId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var sourceVersion: Long = 0

    @Column(name = "brand_token")
    var brandToken: Token<BRAND>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "brand_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var brand: DbBrand? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    @NotFound(action = NotFoundAction.IGNORE)
    lateinit var product: DbProduct

    @Column
    var sourceCreatedAt: DateTime? = null

    // TODO(quinn): Remove this
    @Deprecated("We can't aggregate state safely")
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var state: OrderItem.State = WAITING_ON_ORDER

    @Column(name = "purchase_state", nullable = false)
    @Enumerated(EnumType.STRING)
    var purchaseState: RetailerPurchasedProductPurchaseState = RetailerPurchasedProductPurchaseState.PENDING

    @Column
    var lastPendingAt: DateTime? = null

    @Column
    var lastOrderedAt: DateTime? = null

    @Column
    var lastDeliveredAt: DateTime? = null

    constructor(event: OrderItemEvent) : this() {
        cid = RetailerPurchasedProductId(event.retailerToken!!, event.productToken)
        sourceCreatedAt = event.createdAt
        sourceVersion = event.version
        brandToken = event.brandToken
        state = event.state
        updateFromEvent(event)
    }

    override fun updateFromEvent(event: OrderItemEvent) {
        val newPurchaseState = RetailerPurchasedProductPurchaseState.fromOrderItemState(event.state)
        if (purchaseState != RetailerPurchasedProductPurchaseState.ORDERED) {
            purchaseState = newPurchaseState
        }

        if (newPurchaseState == RetailerPurchasedProductPurchaseState.PENDING) {
            lastPendingAt = maxOf(lastPendingAt ?: event.createdAt, event.createdAt)
        }

        if (newPurchaseState == RetailerPurchasedProductPurchaseState.ORDERED) {
            lastOrderedAt = maxOf(lastOrderedAt ?: event.createdAt, event.createdAt)
        }

        if (event.state == DELIVERED) {
            lastDeliveredAt = maxOf(lastDeliveredAt ?: event.createdAt, event.createdAt)
        }
    }
}
