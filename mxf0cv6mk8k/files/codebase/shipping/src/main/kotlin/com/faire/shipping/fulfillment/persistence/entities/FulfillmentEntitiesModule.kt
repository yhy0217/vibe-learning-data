package com.faire.shipping.fulfillment.persistence.entities

import com.faire.persistence.AbstractCrdbDefaultCustomEntitiesModule
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import kotlin.reflect.KClass

@OptIn(PersistenceInternal::class)
internal object FulfillmentEntitiesModule : AbstractCrdbDefaultCustomEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbFulfillmentCenter::class,
        DbFulfillmentCredentials::class,
        DbFulfillmentInboundShipment::class,
        DbFulfillmentInboundShipmentContainer::class,
        DbFulfillmentInboundShipmentItem::class,
        DbFulfillmentInboundShipmentStatusChange::class,
        DbFulfillmentProductVendorMatches::class,
        DbFulfillmentRequest::class,
        DbFulfillmentRequestItem::class,
        DbFulfillmentShipment::class,
        DbFulfillmentShipmentItem::class,
        DbFulfillmentSyncSettings::class,
    )
}
