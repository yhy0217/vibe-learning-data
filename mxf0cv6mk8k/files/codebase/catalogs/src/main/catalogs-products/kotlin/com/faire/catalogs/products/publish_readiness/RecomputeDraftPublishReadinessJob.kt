package com.faire.catalogs.products.publish_readiness

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

/**
 * Recomputes one product's row in `product_publish_readiness`. The queue deduplicates on [productToken], so a
 * transaction that touches a draft several times publishes one job.
 */
internal data class RecomputeDraftPublishReadinessJob(
    val productToken: Token<PRODUCT>,
) : MqJob
