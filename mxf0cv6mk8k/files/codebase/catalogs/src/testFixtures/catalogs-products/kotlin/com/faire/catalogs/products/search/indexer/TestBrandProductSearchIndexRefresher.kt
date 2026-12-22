package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.service.BrandProductSyncSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.service.SyncIndexRefreshResult
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * No-op test double for [BrandProductSearchIndexRefresher] / [BrandProductSyncSearchIndexRefresher], bound to
 * satisfy the search-index dependency in tests that do not exercise indexing.
 */
@Singleton
internal class TestBrandProductSearchIndexRefresher @Inject constructor() :
    BrandProductSearchIndexRefresher, BrandProductSyncSearchIndexRefresher {
    override fun refreshIndexes(
        requests: List<IndexUpdateRequest>,
        eventTimestampMillis: Long,
        jobProcessingStartTimeMillis: Long,
        mode: IndexRefreshMode,
        aliasOverrides: List<String>,
        useReplica: Boolean,
    ) = Unit

    override fun maybeRefreshIndexSynchronously(
        brandToken: Token<TokenType.BRAND>,
        productToken: Token<TokenType.PRODUCT>,
        source: ProductCreationSource,
        vararg updateScopes: IndexUpdateRequest.UpdateScope,
    ) = Unit

    override fun maybeRefreshIndexSynchronouslyReturningResult(
        brandToken: Token<TokenType.BRAND>,
        productToken: Token<TokenType.PRODUCT>,
        source: ProductCreationSource,
    ): SyncIndexRefreshResult = SyncIndexRefreshResult.NotRefreshed
}
