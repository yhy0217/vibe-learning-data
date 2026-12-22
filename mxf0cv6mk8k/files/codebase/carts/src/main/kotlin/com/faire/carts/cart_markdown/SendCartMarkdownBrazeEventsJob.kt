package com.faire.carts.cart_markdown

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.MqJob
import org.joda.time.DateTime

internal data class SendCartMarkdownBrazeEventsJob(
    val retailerToken: Token<RETAILER>,
    val detectedAtStart: DateTime,
    val detectedAtEnd: DateTime,
) : MqJob
