package com.faire.shipments.events

import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.VersionedEntityEvent

interface DbShippingMigratingReplicatedEntity<E : VersionedEntityEvent> :
    DbMigratingReplicatedEntity<E>
