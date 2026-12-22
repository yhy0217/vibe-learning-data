package com.faire.shipments.events

import com.faire.core.logging.proto.ProductArea
import com.faire.multi_services.MigratingEntity
import com.faire.multi_services.MigratingEntityProductAreaOverride
import com.faire.multi_services.productAreaOverrideWhenSubjectIs
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShippingMigratingEntityProductAreaOverride @Inject constructor() : MigratingEntityProductAreaOverride {

    override fun overrideProductAreaForEntity(entity: MigratingEntity): ProductArea? =
        entity.productAreaOverrideWhenSubjectIs<DbShippingMigratingReplicatedEntity<*>> {
            ProductArea.SHIPPING
        }
}
