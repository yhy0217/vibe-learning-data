package com.faire.catalogs.post_transaction_work.backfill

import app.cash.backfila.client.Backfill
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Backfila identity of the dead-letter re-enqueue backfill.
 *
 * [PostTransactionWorkReEnqueueBackfillOperator] owns all of the backfill's logic and never dispatches through a
 * [Backfill], but the SPI still needs one. Its JVM name is the registered backfill name, matching every other Faire
 * backfill, so embedded Backfila can run it by class in tests; its product-area tag attributes Backfila request spans
 * and logs.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
internal object PostTransactionWorkReEnqueueDeadLettersBackfill : Backfill
