package com.faire.catalogs.products.sync.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

/**
 * Per-product job: recompute the product-level inventory signal rollup for a single product.
 * Published by [InventorySignalUpdateListener] and [InventoryInsightsSignalInputChangeHibernateEventListener]
 * alongside [RecomputeOptionInventorySignalsJob] from the same Hibernate-event transaction. The product job
 * queue installs `DeduperJobPreprocessor`, so N publishes for the same product within a single transaction
 * collapse to 1 before SQS ever sees them.
 *
 * Single-field data class — `equals`/`hashCode` on [productToken] is exactly what the deduper relies on.
 */
internal data class RecomputeProductInventorySignalsJob(
    val productToken: Token<PRODUCT>,
) : MqJob
