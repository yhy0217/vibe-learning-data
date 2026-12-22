package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.shipments.DbShipWithFaireAvailabilityServicesOverrideBase
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.Table
import javax.persistence.Transient

@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_ship_with_faire_available_services_overrides_view")
@Table(name = "ship_with_faire_available_services_overrides")
@TagProductArea(ProductArea.SHIPPING)
class DbShippingShipWithFaireAvailabilityServicesOverrideView : DbShipWithFaireAvailabilityServicesOverrideBase() {
    @Transient
    override val id: Id<DbShippingShipWithFaireAvailabilityServicesOverrideView> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var token: Token<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>
        protected set
}
