package com.faire.catalogs.products.sync.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob

/**
 * Per-option job: recompute the option-level inventory signal for a single product option.
 * Published by [InventorySignalUpdateListener] and [InventoryInsightsSignalInputChangeHibernateEventListener]
 * whenever a signal-input field on that option changes. The companion product-level rollup is handled by
 * [RecomputeProductInventorySignalsJob], which is published in the same publisher transaction so the
 * `DeduperJobPreprocessor` can fan-in N siblings into a single product recompute.
 */
internal data class RecomputeOptionInventorySignalsJob(
    val productOptionToken: Token<PRODUCT_OPTION>,
) : MqJob
