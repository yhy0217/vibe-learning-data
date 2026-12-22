package com.faire.catalogs.products.search.indexer.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.UnshardedPartitionProvider
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.search.indexer.IndexRefreshMode
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.nullIfBlank
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import jakarta.inject.Inject
import jakarta.inject.Singleton

@MovedFrom("com.faire.catalogs.products.search.indexer.BrandProductSearchIndexBackfill")
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@NeverNotify
@Singleton
internal class BrandProductSearchIndexBackfill @Inject constructor(
    private val transactor: Transactor,
    private val catalogsBrandProductSearchIndexRefresher: CatalogsBrandProductSearchIndexRefresher,
    private val clock: Clock,
) : Backfill<DbCatalogProduct, Token<PRODUCT>, BrandProductSearchIndexBackfill.Parameters>() {

    override fun partitionProvider(): PartitionProvider = UnshardedPartitionProvider(transactor)

    override fun primaryKeyName(): String = "token"

    override fun primaryKeyHibernateName(): String = "token"

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): TypedCriteria<DbCatalogProduct> {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            val productTokens = config.parameters.parseProductTokens()
            if (productTokens.isNotEmpty()) {
                addIn(product.token, productTokens)
            }

            val brandTokens = config.parameters.parseBrandTokens()
            if (brandTokens.isNotEmpty()) {
                addIn(product.brandToken, brandTokens)
            }

            // Skip deleted products by default to speed up reindexing,
            // unless includeDeleted=true is specified (needed for certain operations like unindexing deleted products)
            if (!config.parameters.includeDeleted) {
                addNotEq(product.states.lifecycleState, SOFT_DELETED)
            }
        }.asTypedCriteria()
    }

    override fun runBatch(keys: List<Token<PRODUCT>>, config: BackfillConfig<Parameters>) {
        if (config.dryRun) return

        val updateScope = config.parameters.parseUpdateScope()

        val backfillTimeMillis = clock.currentTimeMillis()
        catalogsBrandProductSearchIndexRefresher.refreshIndexes(
            requests = keys.map { productToken ->
                IndexUpdateRequest.of(
                    productToken = productToken,
                    eventTimestampMillis = backfillTimeMillis,
                    updateScope,
                )
            },
            eventTimestampMillis = backfillTimeMillis,
            jobProcessingStartTimeMillis = backfillTimeMillis,
            mode = IndexRefreshMode.ASYNC,
            useReplica = true,
        )
    }

    data class Parameters(
        @Description("product tokens separated by comma, leave blank for all")
        val productTokens: String?,
        @Description("brand tokens separated by comma, leave blank for all")
        val brandTokens: String?,
        @Description("UpdateScope of index refresh, leave blank for FULL")
        val updateScope: String?,
        @Description("Whether to include deleted products (useful for unindexing operations), defaults to false")
        val includeDeleted: Boolean = false,
    ) {
        fun parseProductTokens(): List<Token<PRODUCT>> {
            return productTokens?.split(",")?.map { it.trim().toToken() } ?: listOf()
        }

        fun parseBrandTokens(): List<Token<BRAND>> {
            return brandTokens?.split(",")?.map { it.trim().toToken() } ?: listOf()
        }

        fun parseUpdateScope(): IndexUpdateRequest.UpdateScope {
            return updateScope?.nullIfBlank()
                ?.let { IndexUpdateRequest.UpdateScope.valueOf(it.trim()) }
                ?: IndexUpdateRequest.UpdateScope.FULL
        }
    }
}
