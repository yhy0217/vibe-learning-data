package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.backend_views.DbBrandShippingCarrierReplicatedView
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.MappedSuperclass

/**
 * Column layout shared by every entity mapped to the `brand_shipping_carriers` table on the shipping side.
 *
 * `id`, `token`, `version` and `source_version` are deliberately excluded. The first two are mapped differently by each
 * subclass: shipping's CockroachDB copy is keyed on `token` and carries `source_version`, while MySQL-backed test
 * fixtures (and the monolith table) are keyed on `id`.
 */
@MappedSuperclass
abstract class DbShippingBrandShippingCarrierBase :
    DbTimestampedEntity(),
    DbBrandShippingCarrierReplicatedView,
    DbEntity {

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var shipmentCarrier: ShipmentCarrier
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    internal fun applyCarrierFields(
        brandToken: Token<BRAND>,
        shipmentCarrier: ShipmentCarrier,
        deletedAt: DateTime? = null,
    ) {
        this.brandToken = brandToken
        this.shipmentCarrier = shipmentCarrier
        this.deletedAt = deletedAt
    }
}
