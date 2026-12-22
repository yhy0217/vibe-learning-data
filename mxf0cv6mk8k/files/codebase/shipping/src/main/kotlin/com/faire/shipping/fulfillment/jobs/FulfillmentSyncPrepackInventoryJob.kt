package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

data class FulfillmentSyncPrepackInventoryJob(
    val brandToken: Token<BRAND>,
    val productTokens: List<Token<PRODUCT>>,
) : MqJob
