package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Shipping's CockroachDB copy of the monolith's `brand_orders` table, kept up to date by
 * [com.faire.shipments.event_consumers.ShippingBrandOrderBatchReplicatedEntityEventConsumer].
 *
 * Keyed on `token` because the CRDB table has no `id` column; the monolith remains source of truth.
 *
 * The shipping service should not replicate brand order fields outside of validation for legacy flows. All net-new
 * flows should pass in required order data at service boundaries via request data.
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_brand_orders")
@Table(name = "brand_orders")
class DbShippingBrandOrder :
    DbShippingBrandOrderBase(),
    DbExposedEntity<BRAND_ORDER>,
    DbReplicatedEntity<BrandOrderEvent> {

    @Transient
    override val id: Id<DbShippingBrandOrder> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<BRAND_ORDER>
        protected set

    override fun sync(event: BrandOrderEvent) {
        token = event.token
        applyBrandOrderFields(
            brandToken = event.brandToken,
            state = event.state,
        )
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandOrderEvent) = Unit
}
