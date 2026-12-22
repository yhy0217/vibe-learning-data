package com.faire.catalogs.products.inventory_signals.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

/**
 * Fire-and-forget wrapper that funnels every product-recompute publish through
 * [MaybeRecomputeProductInventorySignalsJobHandler] so the framework's
 * [com.faire.core.jobqueue.DebouncerJobHandler] can dedup per product across SQS messages.
 *
 * Carries a [Set] so a single batch publish (e.g., the listener's pre-commit drain) coalesces
 * into one Maybe-job per drain instead of N.
 */
internal data class MaybeRecomputeProductInventorySignalsJob(
    val productTokens: Set<Token<PRODUCT>>,
) : MqJob
