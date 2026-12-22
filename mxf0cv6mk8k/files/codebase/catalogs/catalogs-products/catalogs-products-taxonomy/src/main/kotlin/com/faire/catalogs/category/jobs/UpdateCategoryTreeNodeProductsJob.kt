package com.faire.catalogs.category.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

/**
 * Job to create or update the category tree node product for a product.
 */
data class UpdateCategoryTreeNodeProductsJob(
    val productToken: Token<PRODUCT>,
) : MqJob
