package com.faire.catalogs.products.taxonomy_predictor.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.jobqueue.MqJob

data class BookAdultLlmFallbackJob(
    val productToken: Token<PRODUCT>,
    val expectedTaxonomyTypeToken: Token<TAXONOMY_TYPE>,
    val purchasableOnly: Boolean = true,
) : MqJob
