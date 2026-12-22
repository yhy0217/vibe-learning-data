package com.faire.shipping.pickups.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.MqJob

internal data class CancelPickupsForCancelledShipmentsJob(
    val brandOrderToken: Token<BRAND_ORDER>,
    val shipmentTokens: List<Token<SHIPMENT>>,
) : MqJob
