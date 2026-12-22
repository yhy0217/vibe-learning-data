package com.faire.catalogs.products.sync.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * Brand-scoped fan-out: after a brand changes `lowStockLeadTimeDays`, paginate through all of the brand's
 * non-deleted product options and publish one [RecomputeBrandInventorySignalsPageJob] per page so the new
 * threshold is applied to option-level signals.
 *
 * Published by `BrandLowStockLeadTimeChangeListener` and consumed by
 * `RecomputeBrandInventorySignalsJobHandler`.
 */
internal data class RecomputeBrandInventorySignalsJob(
    val brandToken: Token<BRAND>,
) : MqJob
