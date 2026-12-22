package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueDefinition
import com.faire.catalogs.post_transaction_work.PostTransactionWorkShardSpace
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_CLAIM_LEASES
import com.faire.product.BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_HANDLER_CONCURRENCY
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh

// The queue's set-once shard space: MUST NOT change once live (see PostTransactionWorkShardSpace). Set high
// up front for headroom and scale concurrency via the claim-lease count instead.
private const val CLAIM_BUCKETS = 256

// Max rows a bucket leases (and processes) per poll cycle; also the handler pool's size and the ceiling for
// BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_HANDLER_CONCURRENCY, so raise this before raising that setting past it.
private const val CLAIM_BATCH_SIZE = 50

/**
 * The post-transaction work queue for brand product search indexing.
 *
 * Uses the framework's default poll interval so buckets are swept often, which keeps pickup latency and the
 * oldest-due age low as publishing rolls out to more products. Scale throughput via the claim-lease count
 * ([BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_CLAIM_LEASES], read each poll cycle so it can be tuned at runtime),
 * never by resizing [CLAIM_BUCKETS] -- it is the queue's set-once shard space (see [PostTransactionWorkShardSpace]).
 * Within a pod, [BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_HANDLER_CONCURRENCY] (also read each poll cycle) sets how many
 * of a bucket's claimed products index in parallel; the two knobs compose, lease count spreading buckets across pods
 * and handler concurrency parallelizing within a pod.
 */
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal object BrandProductSearchIndexWorkQueue : PostTransactionWorkQueueDefinition<BrandProductSearchIndexRefresh> by
PostTransactionWorkQueueDefinition.create<BrandProductSearchIndexRefresh, BrandProductSearchIndexWorkHandler>(
    queueName = "brand-product-search-index",
    claimLeasesSetting = BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_CLAIM_LEASES,
    handlerConcurrencySetting = BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_HANDLER_CONCURRENCY,
    shardSpace = PostTransactionWorkShardSpace(claimBuckets = CLAIM_BUCKETS),
    claimBatchSize = CLAIM_BATCH_SIZE,
    // Every refresh is a FULL reindex that reads current state, so same-product records are interchangeable.
    // Opting in coalesces redundant duplicates and serializes claims per product, so a product's queue depth
    // stays bounded and at most one reindex for it is in flight at a time.
    subjectIsUnitOfWork = true,
)
