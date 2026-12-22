package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.persistence.DbTimestampedEntity
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride
import com.faire.ship_with_faire.CarrierServiceOverrideUtils
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.MappedSuperclass

@MappedSuperclass
abstract class DbShipWithFaireAvailabilityServicesOverrideBase :
    DbTimestampedEntity(),
    Wireable<ShipWithFaireAvailabilityServicesOverride> {
    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    lateinit var carrier: String
        protected set

    @Column(nullable = false)
    lateinit var service: String
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    fun carrierServiceOverride(): CarrierServiceOverride =
        CarrierServiceOverrideUtils.carrierAndServiceToCarrierServiceOverride(carrier = carrier, service = service)

    override fun toWire(wireAdapter: WireAdapter): ShipWithFaireAvailabilityServicesOverride {
        return ShipWithFaireAvailabilityServicesOverride(
            brandToken = brandToken.id,
            carrierServiceOverride = carrierServiceOverride(),
        )
    }

    protected fun applyOverrideFields(
        brandToken: Token<BRAND>,
        carrier: String,
        service: String,
        deletedAt: DateTime? = null,
    ) {
        this.brandToken = brandToken
        this.carrier = carrier
        this.service = service
        this.deletedAt = deletedAt
    }
}
