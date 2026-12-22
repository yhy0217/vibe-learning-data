package com.faire.catalogs.products.inventory_signals.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob

/**
 * Fire-and-forget wrapper that funnels every option-recompute publish through
 * [MaybeRecomputeOptionInventorySignalsJobHandler] so the framework's
 * [com.faire.core.jobqueue.DebouncerJobHandler] can dedup per option across SQS messages.
 *
 * Carries a [Set] so a single batch publish (e.g., the listener's pre-commit drain) coalesces
 * into one Maybe-job per drain instead of N.
 */
internal data class MaybeRecomputeOptionInventorySignalsJob(
    val productOptionTokens: Set<Token<PRODUCT_OPTION>>,
) : MqJob
