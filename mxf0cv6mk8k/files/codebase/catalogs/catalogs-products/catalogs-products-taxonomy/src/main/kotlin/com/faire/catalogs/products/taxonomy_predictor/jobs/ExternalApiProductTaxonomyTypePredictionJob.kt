package com.faire.catalogs.products.taxonomy_predictor.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob
import com.faire.product.ProductCreationSource

data class ExternalApiProductTaxonomyTypePredictionJob(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val source: ProductCreationSource,
) : MqJob
