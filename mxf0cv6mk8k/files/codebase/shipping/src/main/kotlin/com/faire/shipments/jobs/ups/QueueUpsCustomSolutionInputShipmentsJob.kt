package com.faire.shipments.jobs.ups

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.MqJob

internal data class QueueUpsCustomSolutionInputShipmentsJob(
    val nowMillis: Long,
    val entries: List<Entry>,
) : MqJob {
    internal data class Entry(
        val trackingCode: String,
        val shipmentTokens: List<Token<SHIPMENT>>,
    )
}
