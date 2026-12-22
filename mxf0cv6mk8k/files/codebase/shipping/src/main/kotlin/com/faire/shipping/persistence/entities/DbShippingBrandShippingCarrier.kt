package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SHIPPING_CARRIER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.BrandShippingCarrierEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Shipping's CockroachDB copy of the monolith's `brand_shipping_carriers` table, kept up to date by
 * [com.faire.shipments.event_consumers.ShippingBrandShippingCarrierBatchReplicatedEntityEventConsumer].
 *
 * Keyed on `token` because the CRDB table has no `id` column; the monolith remains source of truth.
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_brand_shipping_carriers")
@Table(name = "brand_shipping_carriers")
class DbShippingBrandShippingCarrier :
    DbShippingBrandShippingCarrierBase(),
    DbExposedEntity<BRAND_SHIPPING_CARRIER>,
    DbReplicatedEntity<BrandShippingCarrierEvent> {

    @Transient
    override val id: Id<DbShippingBrandShippingCarrier> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<BRAND_SHIPPING_CARRIER>
        protected set

    override fun sync(event: BrandShippingCarrierEvent) {
        token = event.token
        applyCarrierFields(
            brandToken = event.brandToken,
            shipmentCarrier = event.shipmentCarrier,
            deletedAt = event.deletedAt,
        )
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandShippingCarrierEvent) = Unit
}
