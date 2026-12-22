package com.faire.catalogs.products.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Increments the per-user MANUAL_PRODUCT_CREATED_VIA_SPE milestone after a user manually
 * creates a product. Published after the product-creation transaction commits, so the milestone is only
 * incremented for genuinely created products and never for a rolled-back create. Running it through the job
 * framework keeps the milestone write off the create request's latency path and retries it on failure.
 */
@TagProductArea(ProductArea.WEB_BRIDGE)
internal data class IncrementManualProductCreationMilestoneJob(
    val brandToken: Token<BRAND>,
    val userToken: Token<USER>,
) : MqJob
