package com.faire.carts.issues.auto_resolution

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.jobqueue.MqJob
import com.faire.proto.data.CartItemIssue

internal data class MarkStaleCartItemResolutionAsDeletableJob(
    val cartItemToken: Token<CART_ITEM>,
    val reason: CartItemIssue.Reason,
) : MqJob
