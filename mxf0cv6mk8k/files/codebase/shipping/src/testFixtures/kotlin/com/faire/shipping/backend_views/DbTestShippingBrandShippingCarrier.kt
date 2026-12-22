package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SHIPPING_CARRIER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.BrandShippingCarrierEvent
import com.faire.shipping.persistence.entities.DbShippingBrandShippingCarrierBase
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Transient

/**
 * MySQL-schema fixture for the monolith's `brand_shipping_carriers` table, used by shipping's MySQL-backed
 * integration tests.
 *
 * Shares its column layout with [com.faire.shipping.persistence.entities.DbShippingBrandShippingCarrier] via
 * [DbShippingBrandShippingCarrierBase]. It exists separately because the MySQL table is keyed on an auto-increment
 * `id` and has no `source_version` column, so the CockroachDB entity cannot be mapped against it. Only one writable
 * entity per table may be bound in a given application, so `TestShippingPersistenceModule` binds this twin for
 * MySQL tests and the CRDB entity for CRDB tests. Rows are seeded by consuming [BrandShippingCarrierEvent]
 * ([ShippingBrandShippingCarrierSeeder]) rather than inserting directly.
 */
@YawnEntity
@Entity(name = "test_shipping_brand_shipping_carriers")
@Table(name = "brand_shipping_carriers")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingBrandShippingCarrier internal constructor() :
    DbShippingBrandShippingCarrierBase(),
    DbExposedEntity<BRAND_SHIPPING_CARRIER>,
    DbReplicatedEntity<BrandShippingCarrierEvent> {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestShippingBrandShippingCarrier>

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<BRAND_SHIPPING_CARRIER>
        protected set

    @Transient
    override var sourceVersion: Long = 0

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
