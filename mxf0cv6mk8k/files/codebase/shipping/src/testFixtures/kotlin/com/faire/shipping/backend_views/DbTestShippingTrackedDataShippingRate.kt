package com.faire.shipping.backend_views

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
 * MySQL-schema fixture for the monolith's `tracked_data_shipping_rates` table, used by shipping's MySQL-backed
 * integration tests.
 *
 * Shares its column layout with [com.faire.shipping.persistence.entities.DbShippingTrackedDataShippingRate] via
 * [DbTrackedDataShippingRateBase]. It exists separately because the MySQL table is keyed on `id` and has no
 * `source_version` column, so the CockroachDB entity cannot be mapped against it. Only one writable entity per table
 * may be bound in a given application, so `TestShippingPersistenceModule` binds this twin for MySQL tests and the
 * CRDB entity for CRDB tests. Rows are seeded by consuming [TrackedDataShippingRateEvent]
 * ([ShippingTrackedDataShippingRateSeeder]) rather than inserting directly.
 */
@YawnEntity
@Entity(name = "test_shipping_tracked_data_shipping_rates")
@Table(name = "tracked_data_shipping_rates")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingTrackedDataShippingRate internal constructor() :
    DbTrackedDataShippingRateBase(),
    DbExposedEntity<TRACKED_DATA_SHIPPING_RATE>,
    DbReplicatedEntity<TrackedDataShippingRateEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbTestShippingTrackedDataShippingRate>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false)
    override lateinit var token: Token<TRACKED_DATA_SHIPPING_RATE>
        protected set

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: TrackedDataShippingRateEvent) {
        token = event.token
        applyTrackedDataShippingRateFields(event)
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: TrackedDataShippingRateEvent) {
        id = Id.generate()
    }
}
