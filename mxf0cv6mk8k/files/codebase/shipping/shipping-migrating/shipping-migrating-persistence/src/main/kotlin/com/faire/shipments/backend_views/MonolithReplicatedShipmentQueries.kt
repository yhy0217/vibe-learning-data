package com.faire.shipments.backend_views

import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityWithTokenQueries

object MonolithReplicatedShipmentQueries :
    EntityWithTokenQueries<DbMonolithReplicatedShipment, SHIPMENT>(DbMonolithReplicatedShipment::class.java)
