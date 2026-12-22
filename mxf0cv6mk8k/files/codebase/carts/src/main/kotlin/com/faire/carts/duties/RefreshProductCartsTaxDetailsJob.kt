package com.faire.carts.duties

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

internal data class RefreshProductCartsTaxDetailsJob(
    val productToken: Token<PRODUCT>,
    val pageNumber: Int = 0,
) : MqJob
