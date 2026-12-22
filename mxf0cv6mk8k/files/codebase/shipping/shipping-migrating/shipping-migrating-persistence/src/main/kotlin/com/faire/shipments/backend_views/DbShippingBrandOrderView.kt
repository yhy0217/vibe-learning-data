package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.proto.data.BrandOrder
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

/**
 * Shipping view of a brand order. Use only for user ownership over data referenced by brand order
 * token. The shipping service should generally not be orders-aware.
 */
@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_brand_orders_view")
@Table(name = "brand_orders")
@TagProductArea(ProductArea.SHIPPING)
class DbShippingBrandOrderView :
    DbShippingBrandOrderReplicatedView() {

    @Transient
    override val id: Id<DbShippingBrandOrderView> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, insertable = false)
    override lateinit var token: Token<TokenType.BRAND_ORDER>

    @Column(nullable = false, updatable = false, insertable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandOrder.State
}
