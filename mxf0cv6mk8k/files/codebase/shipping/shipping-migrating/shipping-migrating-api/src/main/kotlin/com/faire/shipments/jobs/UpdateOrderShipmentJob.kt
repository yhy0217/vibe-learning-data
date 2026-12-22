package com.faire.shipments.jobs

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.MqJob

data class UpdateOrderShipmentJob(
    val shipmentTokens: List<Token<SHIPMENT>>,
) : MqJob {
    companion object {
        const val UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS = 3
    }
}
