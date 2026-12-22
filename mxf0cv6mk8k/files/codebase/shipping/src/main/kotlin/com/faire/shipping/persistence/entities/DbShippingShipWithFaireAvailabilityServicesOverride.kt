package com.faire.shipping.persistence.entities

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
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_ship_with_faire_available_services_overrides")
@Table(name = "ship_with_faire_available_services_overrides")
class DbShippingShipWithFaireAvailabilityServicesOverride internal constructor() :
    DbShipWithFaireAvailabilityServicesOverrideBase(),
    DbExposedEntity<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>,
    DbReplicatedEntity<ShipWithFaireAvailabilityServicesOverrideEvent> {
    @Transient
    override val id: Id<DbShippingShipWithFaireAvailabilityServicesOverride> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>
        protected set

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

    override fun initialize(session: WriteSession, event: ShipWithFaireAvailabilityServicesOverrideEvent) = Unit
}
