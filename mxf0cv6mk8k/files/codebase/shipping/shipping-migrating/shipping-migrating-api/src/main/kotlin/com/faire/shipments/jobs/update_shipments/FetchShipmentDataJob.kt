package com.faire.shipments.jobs.update_shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.MqJob

data class FetchShipmentDataJob(
    val shipmentTokens: List<Token<SHIPMENT>>,
) : MqJob
