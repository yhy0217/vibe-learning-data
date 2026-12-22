package com.faire.catalogs.products.service

import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueDefinition
import com.faire.catalogs.post_transaction_work.PostTransactionWorkShardSpace
import com.faire.catalogs.products.settings.CatalogsProductsSetting.BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES
import com.faire.catalogs.products.settings.CatalogsProductsSetting.BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.back_in_stock.ProductBackInStockNotification

// The queue's set-once shard space: MUST NOT shrink once live (see PostTransactionWorkShardSpace). At the ~15.8K/min
// peak this is about one notification per bucket per second, well inside one bucket's claim batch per poll.
private const val CLAIM_BUCKETS = 256

private const val CLAIM_BATCH_SIZE = 50

/**
 * The post-transaction work queue for back-in-stock notifications, one subject per product or product option.
 *
 * Records for one subject carry identical payloads, and every consumer of the published event re-reads current
 * state, so the queue coalesces each subject's pending records into one handler run. An option that goes out of stock
 * and back within the few seconds before pickup therefore emits one event, and the restock listener drops it if the
 * option is no longer on sale. Coalescing also lets the worker run up to
 * [BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY] different subjects in parallel on each pod. Scale throughput
 * across pods with [BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES], read each poll cycle.
 */
@TagProductArea(ProductArea.INVENTORY)
object BackInStockNotificationWorkQueue : PostTransactionWorkQueueDefinition<ProductBackInStockNotification> by
PostTransactionWorkQueueDefinition.create<ProductBackInStockNotification, ProductBackInStockNotificationWorkHandler>(
    queueName = "product-back-in-stock-notification",
    claimLeasesSetting = BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES,
    handlerConcurrencySetting = BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY,
    shardSpace = PostTransactionWorkShardSpace(claimBuckets = CLAIM_BUCKETS),
    claimBatchSize = CLAIM_BATCH_SIZE,
    subjectIsUnitOfWork = true,
)
