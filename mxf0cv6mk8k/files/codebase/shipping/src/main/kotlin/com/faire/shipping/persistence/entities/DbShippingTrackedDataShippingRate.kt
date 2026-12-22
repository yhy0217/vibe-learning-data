package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.TRACKED_DATA_SHIPPING_RATE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.DbTrackedDataShippingRateBase
import com.faire.shipments.TrackedDataShippingRateEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Shipping's CockroachDB copy of the monolith's `tracked_data_shipping_rates` table, kept up to date by
 * [com.faire.shipments.event_consumers.ShippingTrackedDataShippingRateBatchReplicatedEntityEventConsumer].
 *
 * Keyed on `token` because the CRDB table has no `id` column; the monolith remains source of truth.
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_tracked_data_shipping_rates")
@Table(name = "tracked_data_shipping_rates")
class DbShippingTrackedDataShippingRate internal constructor() :
    DbTrackedDataShippingRateBase(),
    DbExposedEntity<TRACKED_DATA_SHIPPING_RATE>,
    DbReplicatedEntity<TrackedDataShippingRateEvent> {
    @Transient
    override val id: Id<DbShippingTrackedDataShippingRate> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<TRACKED_DATA_SHIPPING_RATE>
        protected set

    override fun sync(event: TrackedDataShippingRateEvent) {
        token = event.token
        applyTrackedDataShippingRateFields(event)
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: TrackedDataShippingRateEvent) = Unit
}
