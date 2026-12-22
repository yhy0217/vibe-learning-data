package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.DbShipWithFaireAvailabilityServicesOverrideBase
import com.faire.shipments.ShipWithFaireAvailabilityServicesOverrideEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "test_shipping_ship_with_faire_available_services_overrides")
@Table(name = "ship_with_faire_available_services_overrides")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingShipWithFaireAvailabilityServicesOverride internal constructor() :
    DbShipWithFaireAvailabilityServicesOverrideBase(),
    DbExposedEntity<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>,
    DbReplicatedEntity<ShipWithFaireAvailabilityServicesOverrideEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbTestShippingShipWithFaireAvailabilityServicesOverride>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>
        protected set

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: ShipWithFaireAvailabilityServicesOverrideEvent) {
        token = event.token
        applyOverrideFields(
            brandToken = event.brandToken,
            carrier = event.carrier,
            service = event.service,
            deletedAt = event.deletedAt,
        )
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ShipWithFaireAvailabilityServicesOverrideEvent) {
        id = Id.generate()
    }
}
