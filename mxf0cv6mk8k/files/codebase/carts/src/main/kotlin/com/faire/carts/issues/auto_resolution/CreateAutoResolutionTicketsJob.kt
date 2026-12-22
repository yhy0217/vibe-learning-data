package com.faire.carts.issues.auto_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.MqJob

internal data class CreateAutoResolutionTicketsJob(
    val brandCartTokens: Collection<Token<BRAND_CART>>,
) : MqJob
