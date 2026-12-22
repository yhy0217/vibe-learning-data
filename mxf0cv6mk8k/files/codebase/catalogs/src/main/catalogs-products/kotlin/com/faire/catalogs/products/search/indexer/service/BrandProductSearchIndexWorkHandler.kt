package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.post_transaction_work.PostTransactionWorkHandler
import com.faire.catalogs.products.search.indexer.BrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.IndexRefreshMode
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Handles durable [BrandProductSearchIndexRefresh] work by refreshing the brand product search index.
 *
 * The payload is decoded to an [IndexUpdateRequest] by [IndexUpdateRequest.fromBrandProductSearchIndexRefresh],
 * which expands the payload's single scope to the calculators to run; this handler then calls
 * [BrandProductSearchIndexRefresher.refreshIndexes] in [IndexRefreshMode.ASYNC]. The refresh is an
 * idempotent Elasticsearch upsert, so redelivery after a claim expiry or reclaim is safe.
 */
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@Singleton
internal class BrandProductSearchIndexWorkHandler @Inject constructor(
    private val brandProductSearchIndexRefresher: BrandProductSearchIndexRefresher,
    private val clock: Clock,
) : PostTransactionWorkHandler<BrandProductSearchIndexRefresh> {
    override fun handle(payload: BrandProductSearchIndexRefresh) {
        val request = IndexUpdateRequest.fromBrandProductSearchIndexRefresh(payload)
        brandProductSearchIndexRefresher.refreshIndexes(
            requests = listOf(request),
            eventTimestampMillis = request.eventTimestampMillis,
            jobProcessingStartTimeMillis = clock.currentTimeMillis(),
            mode = IndexRefreshMode.ASYNC,
        )
    }
}
