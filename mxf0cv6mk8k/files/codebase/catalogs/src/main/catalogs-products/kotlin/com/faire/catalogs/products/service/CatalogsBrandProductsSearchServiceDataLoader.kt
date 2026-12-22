package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProductCreationSource
import com.faire.catalogs.persistence.queries.ProductCreationSourceQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.persistence.queries.BrandProductsQueries
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductsFilterRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CatalogsBrandProductsSearchServiceDataLoader @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
) : BrandProductsSearchService.DataLoader, BrandProductsSearchService.SearchDataLoader {
    override fun getBrandProductCount(brandToken: Token<BRAND>): Long {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductsQueries.getBrandProductCount(session, brandToken)
        }
    }

    override fun getCountsByRequestedState(
        request: GetProductsRequest,
    ): Map<BrandProductsFilterRequest.StateCategory, Long> = transactor.callPrimaryReadOnly { session ->
        BrandProductsQueries.getCountsByRequestState(
            session = session,
            brandToken = request.brandToken,
            productFilters = request.productFilters.toQuery(),
            hasBrandProductFilters = request.productFilters.hasBrandProductFilters,
        )
    }

    override fun queryProducts(
        request: GetProductsRequest,
    ): BrandProductsSearchService.ProductQueryResult {
        val queryResult = transactor.callPrimaryReadOnly { session ->
            if (request.productFilters.hasBrandProductFilters) {
                BrandProductsQueries.getPaginatedProductsWithBrandProductFilters(
                    session = session,
                    brandToken = request.brandToken,
                    pageNumber = request.pageNumber.toInt(),
                    pageSize = request.pageSize.toInt(),
                    sortBy = request.sortBy,
                    productFilters = request.productFilters.toQuery(),
                )
            } else {
                BrandProductsQueries.getPaginatedProducts(
                    session = session,
                    brandToken = request.brandToken,
                    pageNumber = request.pageNumber.toInt(),
                    pageSize = request.pageSize.toInt(),
                    sortBy = request.sortBy,
                    productFilters = request.productFilters.toQuery(),
                )
            }.transformResults { getWireAdapterGenerator(request.overrideLocaleKey)().toWire(it) }
        }

        return BrandProductsSearchService.ProductQueryResult(
            products = queryResult.results,
            totalCount = queryResult.totalCount,
            // This data loader uses database queries and doesn't support bestseller aggregation yet.
            bestsellerCount = 0L,
        )
    }

    override fun findCreationSourceForProducts(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductCreationSource> = transactor.callPrimaryReadOnly { session ->
        ProductCreationSourceQueries.findCreationSourceForProducts(session, productTokens)
            .mapValues { (_, dbProductCreationSource) ->
                ProductCreationSource.fromEntity(session, dbProductCreationSource)
            }
    }

    override fun getProductTaxonomyTypes(
        request: GetProductsRequest,
        wireAdapterGenerator: () -> WireAdapter,
    ): List<TaxonomyType> = transactor.callPrimaryReadOnly { session ->
        BrandProductsQueries.getProductTaxonomyTypes(
            session = session,
            brandToken = request.brandToken,
            productFilters = request.productFilters.toQuery(),
        ).map { wireAdapterGenerator().toWire(it) }
    }

    override fun getRecentlyAddedDraftProduct(
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
        recentDays: Int,
    ): QueryResultWithTotalCount<Product> = transactor.callPrimaryReadOnly { session ->
        BrandProductsQueries.getRecentlyAddedDraftProducts(
            session = session,
            brandToken = brandToken,
            pageNumber = pageNumber,
            pageSize = pageSize,
            earliestCreatedAt = clock.currentDateTime().minusDays(recentDays),
        ).transformResults { wireAdapter.toWire(it) }
    }

    override fun getRecentlyAddedDraftProductCountAndLatestCreatedAt(
        brandToken: Token<BRAND>,
        recentDays: Int,
    ): BrandProductsSearchService.RecentlyAddedDraftProductQueryResult? {
        val result = transactor.callPrimaryReadOnly { session ->
            BrandProductsQueries.getRecentlyAddedDraftProductCountAndLatestCreatedAt(
                session = session,
                brandToken = brandToken,
                earliestCreatedAt = clock.currentDateTime().minusDays(recentDays),
            )
        } ?: return null

        return BrandProductsSearchService.RecentlyAddedDraftProductQueryResult(
            totalCount = result.totalCount,
            latestCreatedAt = result.latestCreatedAt?.let { DateTime(it) },
        )
    }

    override fun getPaginatedProducts(
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
        query: String?,
        prefixMatchSkuOnly: Boolean,
        enableOptionLevelFiltering: Boolean,
        selectabilityFilter: BrandProductsSearchService.ProductSelectabilityFilter,
        returnUnselectableProducts: Boolean,
        searchFilter: BrandProductsSearchService.ProductSearchFilter,
        sortBy: SearchEligibleProductsRequest.SortBy?,
    ): QueryResultWithTotalCount<Product> = transactor.callPrimaryReadOnly { session ->
        if (enableOptionLevelFiltering) {
            BrandProductsQueries.getPaginatedProductsWithOptionLevelFiltering(
                session = session,
                brandToken = brandToken,
                pageNumber = pageNumber,
                pageSize = pageSize,
                query = query,
                prefixMatchSkuOnly = prefixMatchSkuOnly,
                searchFilter = searchFilter.toQuery(),
                selectabilityFilter = selectabilityFilter.toQuery(),
                returnUnselectableProducts = returnUnselectableProducts,
                sortBy = sortBy,
            )
        } else {
            BrandProductsQueries.getPaginatedProducts(
                session = session,
                brandToken = brandToken,
                pageNumber = pageNumber,
                pageSize = pageSize,
                query = query,
                prefixMatchSkuOnly = prefixMatchSkuOnly,
                searchFilter = searchFilter.toQuery(),
                selectabilityFilter = selectabilityFilter.toQuery(),
                returnUnselectableProducts = returnUnselectableProducts,
                sortBy = sortBy,
            )
        }.transformResults { wireAdapter.toWire(it) }
    }

    override fun findByGtin(
        brandToken: Token<BRAND>,
        gtin: String,
    ): Product? = transactor.callPrimaryReadOnly { session ->
        BrandProductsQueries.findByGtin(
            session = session,
            brandToken = brandToken,
            gtin = gtin,
        )?.let { wireAdapter.toWire(it) }
    }

    override fun findBySku(
        brandToken: Token<BRAND>,
        sku: String,
    ): Product? = transactor.callPrimaryReadOnly { session ->
        BrandProductsQueries.findBySku(
            session = session,
            brandToken = brandToken,
            sku = sku,
        )?.let { wireAdapter.toWire(it) }
    }

    override fun findByToken(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): Product? = transactor.callPrimaryReadOnly { session ->
        ProductQueries.singleOrNullByTokenAndBrand(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            includeDeleted = false,
        )?.let { wireAdapter.toWire(it) }
    }

    private fun getWireAdapterGenerator(overrideLocaleKey: LocaleKey?): () -> WireAdapter {
        return if (overrideLocaleKey != null) {
            { dynamoLocalizableWireAdapterFactory.create(overrideLocaleKey) }
        } else {
            { wireAdapter }
        }
    }
}

internal fun ProductCreationSource.Companion.fromEntity(
    session: ReadSession,
    dbProductCreationSource: DbCatalogProductCreationSource,
): ProductCreationSource {
    return ProductCreationSource(
        createdBy = dbProductCreationSource.createdBy,
        createdByUserToken = dbProductCreationSource.createdByUserToken,
        createdWith = dbProductCreationSource.createdWith,
        createdWithApiPartnerToken = dbProductCreationSource.createdWithApiPartnerToken,
    )
}

private fun BrandProductsSearchService.InternalProductFilters.toQuery(): BrandProductsQueries.InternalProductFilters {
    return BrandProductsQueries.InternalProductFilters(
        state = state,
        query = query,
        productTypeFilters = productTypeFilters,
        brandAvailability = brandAvailability,
        brandProductFilters = brandProductFilters,
        webBridgeImportJobTokens = webBridgeImportJobTokens,
    )
}

private fun BrandProductsSearchService.ProductSelectabilityFilter.toQuery():
    BrandProductsQueries.ProductSelectabilityFilter {
    return BrandProductsQueries.ProductSelectabilityFilter(
        excludeNotForSaleProducts = excludeNotForSaleProducts,
        preorderFilter = preorderFilter,
        shippingWindow = shippingWindow,
    )
}

private fun BrandProductsSearchService.ProductSearchFilter.toQuery(): BrandProductsQueries.ProductSearchFilter {
    return BrandProductsQueries.ProductSearchFilter(
        excludeOpenSizingProducts = excludeOpenSizingProducts,
        excludeCustomizableProducts = excludeCustomizableProducts,
        brandProductTagTokens = brandProductTagTokens,
        excludeProductBasedCollectionTokens = excludeProductBasedCollectionTokens,
    )
}
