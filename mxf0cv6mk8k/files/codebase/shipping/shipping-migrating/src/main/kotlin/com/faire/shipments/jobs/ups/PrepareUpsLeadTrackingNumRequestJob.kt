package com.faire.shipments.jobs.ups

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.jobqueue.MqJob

data class PrepareUpsLeadTrackingNumRequestJob(
    val shipmentTokens: List<Token<TokenType.SHIPMENT>>,
) : MqJob
