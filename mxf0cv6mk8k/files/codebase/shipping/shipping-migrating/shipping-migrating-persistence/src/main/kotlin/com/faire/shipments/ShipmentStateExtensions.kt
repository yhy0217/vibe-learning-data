package com.faire.shipments

import com.faire.shipments.backend_views.DbShipmentReplicatedView
import com.faire.shipments.jobs.waitsOnCarrierData

fun DbShipmentReplicatedView.hasFinalizedCosts(): Boolean = state.hasFinalizedCosts()

val DbShipmentReplicatedView.isWaitingOnCarrierData: Boolean
    get() = fulfillmentMethod.waitsOnCarrierData() && !hasFinalizedCosts()
