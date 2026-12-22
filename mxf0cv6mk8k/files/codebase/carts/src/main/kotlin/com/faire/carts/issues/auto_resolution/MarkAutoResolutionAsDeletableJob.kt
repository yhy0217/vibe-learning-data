package com.faire.carts.issues.auto_resolution

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.jobqueue.MqJob

internal data class MarkAutoResolutionAsDeletableJob(
    val cartItemToken: Token<CART_ITEM>,
) : MqJob
