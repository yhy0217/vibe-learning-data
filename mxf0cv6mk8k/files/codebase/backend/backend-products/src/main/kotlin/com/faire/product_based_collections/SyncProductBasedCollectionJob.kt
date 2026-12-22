package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

internal data class SyncProductBasedCollectionJob(
    val productToken: Token<PRODUCT>,
) : MqJob
