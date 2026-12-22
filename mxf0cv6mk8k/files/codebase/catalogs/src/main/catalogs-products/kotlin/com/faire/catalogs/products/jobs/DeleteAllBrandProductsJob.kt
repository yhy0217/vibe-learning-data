package com.faire.catalogs.products.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob
import com.faire.product.ProductCreationSource

/**
 * Enqueuing this job means all products for [brandToken] will be deleted.
 */
internal data class DeleteAllBrandProductsJob(
    val brandToken: Token<BRAND>,
    val changeSource: ProductCreationSource,
) : MqJob
