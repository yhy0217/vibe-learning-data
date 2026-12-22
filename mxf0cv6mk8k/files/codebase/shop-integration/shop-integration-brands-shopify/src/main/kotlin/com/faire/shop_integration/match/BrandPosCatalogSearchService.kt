package com.faire.shop_integration.match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.Page
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.proto.data.PaginationData
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.RetailerPosItemVariationSummary
import com.faire.shop_integration.SearchPosProductSummary
import com.faire.shop_integration.SearchProductsToImportResponse
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.BrandPosProductQueries
import com.faire.shop_integration.match.BrandPosCatalogSearcher.SearchResult
import com.faire.shop_integration.match.BrandPosCatalogSearcher.SearchTotalCounts
import com.faire.shop_integration.persistence.ShopIntegrationDatabase
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosImageV2Queries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.util.PosQueryUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandPosCatalogSearchService @Inject constructor(
    private val transactor: Transactor,
    private val shopIntegrationDatabaseProvider: Provider<ShopIntegrationDatabase>,
) : BrandPosCatalogSearcher {

    override fun searchUnlinkedCatalogForBrand(
        posLinkId: Id<DbPosLink>,
        query: String?,
        searchBy: PosProductOptionSearchBy,
        pageNumber: Long,
        pageSize: Long,
    ): SearchProductsToImportResponse {
        val (productSummaries, searchTotals) = buildProductSummariesAndSearchTotals(
            posLinkId = posLinkId,
            query = query,
            searchBy = searchBy,
            includeInvalid = false,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )

        return SearchProductsToImportResponse(
            products = productSummaries,
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = Page.calculatePageCount(searchTotals.totalProducts, pageSize),
                totalResults = searchTotals.totalProducts,
            ),
            totalProducts = searchTotals.totalProducts,
            totalProductVariants = searchTotals.totalProductOptions,
        )
    }

    override fun buildProductSummariesAndSearchTotals(
        posLinkId: Id<DbPosLink>,
        query: String?,
        searchBy: PosProductOptionSearchBy,
        pageNumber: Long,
        pageSize: Long,
        includeInvalid: Boolean,
    ): Pair<List<SearchPosProductSummary>, SearchTotalCounts> {
        return transactor.callReplicaReadOnly { session ->
            val (searchResults, searchTotals) = session.runSlowQuery {
                searchProductsToImport(
                    posLinkId = posLinkId,
                    query = query,
                    searchBy = searchBy,
                    includeInvalid = includeInvalid,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                )
            }

            val imageIds = searchResults.mapNotNull { it.productImageId?.toId<DbPosImageV2>() }
            val posProductOptionIds = searchResults
                .flatMap { it.productOptionIds.split(",") }
                .map { it.toId<DbPosProductOption>() }
            val imageUrlById = PosImageV2Queries.findByIds(session, imageIds)
                .filter { it.externalUrl != null || it.sourceUrl != null }
                .associate { it.id to (it.externalUrl ?: it.sourceUrl)!! }
            val productOptionsById = PosProductOptionQueries.findExternalIdAndNameByIds(
                session = session,
                posLinkId = posLinkId,
                ids = posProductOptionIds,
            )

            val productSummaries = searchResults.map { productToImport ->
                SearchPosProductSummaryBuilder.build(productToImport, imageUrlById, productOptionsById)
            }

            Pair(productSummaries, searchTotals)
        }
    }

    override fun searchProducts(
        posLinkId: Id<DbPosLink>,
        query: String,
        maxResults: Int,
        searchBy: PosProductOptionSearchBy?,
    ): List<RetailerPosItemVariationSummary> {
        return transactor.callReplicaReadOnly { session ->
            PosProductOptionQueries.searchProducts(session, posLinkId, query, maxResults, searchBy)
                .map { it.toRetailerPosItemVariationSummary() }
        }
    }

    override fun searchProductsToImport(
        posLinkId: Id<DbPosLink>,
        query: String?,
        searchBy: PosProductOptionSearchBy,
        includeInvalid: Boolean,
        pageNumber: Long,
        pageSize: Long,
    ): Pair<List<SearchResult>, SearchTotalCounts> {
        if (query.isNullOrBlank()) {
            val searchResults = shopIntegrationDatabaseProvider.get()
                .posProductQueries
                .findProductsToImport(
                    posLinkId = posLinkId.id,
                    includeInvalid = includeInvalid,
                    pageSize = pageSize,
                    pageOffset = (pageNumber - 1) * pageSize,
                )
                .executeAsList()
                .map { result ->
                    SearchResult(
                        productExternalId = result.productExternalId,
                        productName = result.productName,
                        productOptionIds = result.productOptionIds,
                        productImageId = result.productImageId,
                    )
                }
            val searchTotalResult = shopIntegrationDatabaseProvider.get()
                .posProductQueries
                .findProductsToImportTotalCount(posLinkId = posLinkId.id, includeInvalid = includeInvalid)
                .executeAsOne()
            val searchTotals = SearchTotalCounts(
                totalProducts = searchTotalResult.totalProducts,
                totalProductOptions = searchTotalResult.totalProductOptions,
            )
            return Pair(searchResults, searchTotals)
        }
        val searchQuery = "%${PosQueryUtils.sqlEscapeString(query)}%"
        return when (searchBy) {
            PosProductOptionSearchBy.SKU -> {
                val searchResults = shopIntegrationDatabaseProvider.get()
                    .posProductQueries
                    .findProductsToImportByOptionSku(
                        posLinkId = posLinkId.id,
                        searchQuery = searchQuery,
                        pageSize = pageSize,
                        pageOffset = (pageNumber - 1) * pageSize,
                    )
                    .executeAsList()
                    .map { result ->
                        SearchResult(
                            productExternalId = result.productExternalId,
                            productName = result.productName,
                            productOptionIds = result.productOptionIds,
                            productImageId = result.productImageId,
                        )
                    }

                val searchTotalResult = shopIntegrationDatabaseProvider.get()
                    .posProductQueries
                    .findProductsToImportByOptionSkuTotalCount(posLinkId = posLinkId.id, searchQuery = searchQuery)
                    .executeAsOne()
                val searchTotals = SearchTotalCounts(
                    totalProducts = searchTotalResult.totalProducts,
                    totalProductOptions = searchTotalResult.totalProductOptions,
                )
                return Pair(searchResults, searchTotals)
            }
            PosProductOptionSearchBy.NAME -> {
                val searchResults = shopIntegrationDatabaseProvider.get()
                    .posProductQueries
                    .findProductsToImportByOptionName(
                        posLinkId = posLinkId.id,
                        searchQuery = searchQuery,
                        pageSize = pageSize,
                        pageOffset = (pageNumber - 1) * pageSize,
                    )
                    .executeAsList()
                    .map { result ->
                        SearchResult(
                            productExternalId = result.productExternalId,
                            productName = result.productName,
                            productOptionIds = result.productOptionIds,
                            productImageId = result.productImageId,
                        )
                    }

                val searchTotalResult = shopIntegrationDatabaseProvider.get()
                    .posProductQueries
                    .findProductsToImportByOptionNameTotalCount(posLinkId = posLinkId.id, searchQuery = searchQuery)
                    .executeAsOne()
                val searchTotals = SearchTotalCounts(
                    totalProducts = searchTotalResult.totalProducts,
                    totalProductOptions = searchTotalResult.totalProductOptions,
                )
                Pair(searchResults, searchTotals)
            }
            PosProductOptionSearchBy.PRODUCT_NAME -> {
                val searchResults = shopIntegrationDatabaseProvider.get()
                    .posProductQueries
                    .findProductsToImportByProductName(
                        posLinkId = posLinkId.id,
                        searchQuery = searchQuery,
                        pageSize = pageSize,
                        pageOffset = (pageNumber - 1) * pageSize,
                    ).executeAsList()
                    .map { result ->
                        SearchResult(
                            productExternalId = result.productExternalId,
                            productName = result.productName,
                            productOptionIds = result.productOptionIds,
                            productImageId = result.productImageId,
                        )
                    }

                val searchTotalResult = shopIntegrationDatabaseProvider.get()
                    .posProductQueries
                    .findProductsToImportByProductNameTotalCount(posLinkId = posLinkId.id, searchQuery = searchQuery)
                    .executeAsOne()
                val searchTotals = SearchTotalCounts(
                    totalProducts = searchTotalResult.totalProducts,
                    totalProductOptions = searchTotalResult.totalProductOptions,
                )
                Pair(searchResults, searchTotals)
            }
            PosProductOptionSearchBy.POS_PRODUCT_OPTION_SEARCH_BY_UNKNOWN ->
                throw IllegalArgumentException("Unknown search option: $searchBy")
        }
    }

    override fun countShopifyProductsForBrand(brandToken: Token<BRAND>): Long? {
        return transactor.callReplicaReadOnly { session ->
            val posLinkId = BrandLinkQueries.singleActiveShopifyPosLinkIdForBrand(session, brandToken)
                ?: return@callReplicaReadOnly null

            BrandPosProductQueries.countActiveProducts(session, posLinkId)
        }
    }
}
