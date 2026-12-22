package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.jobqueue.MqJob

data class RetailerBrandInsightNewProductBasedCollectionJob(
    val productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
) : MqJob
