// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.arrangement

import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.splitByWhitespace
import com.faire.core.Page
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrand
import com.faire.core.cache.getProducts
import com.faire.core.protos.isNew
import com.faire.core.protos.isNewProduct
import com.faire.core.time.Clock
import com.faire.core.time.timeAtStartOfDay
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.BackendProductImageSelector.selectProductImage
import com.faire.product.ProductOptionPriceProvider
import com.faire.proto.data.GetMarketplaceArrangementProductsResponse
import com.faire.proto.data.GetMarketplaceArrangementProductsResponse.MarketplaceArrangementProduct
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Product
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.internal.backend.MakerProduct
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.maker_products.MakerProductsRetriever
import com.faire.search.ranking.brandpage.BrandPageRankingFunction
import com.faire.search.ranking.brandpage.BrandPageRankingPipeline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.apache.commons.lang3.StringUtils

@Singleton
internal class MarketplaceArrangementLoader @Inject constructor(
    private val shopPreferencesFetcher: ShopPreferencesFetcher,
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val makerProductsRetriever: MakerProductsRetriever,
    private val clock: Clock,
    private val stringTranslator: StringTranslator,
    private val searchBrandProductsClient: SearchBrandProductsClient,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
) {
    fun load(
        brandToken: Token<BRAND>,
        query: String? = null,
        pageNumber: Long? = 1L,
        pageSize: Long? = 20L,
    ): GetMarketplaceArrangementProductsResponse {
        val nonNullablePageNumber = pageNumber ?: 1L
        val nonNullablePageSize = pageSize ?: 20L

        if (shopPreferencesFetcher.get(brandToken).useCustomProductSort != true) {
            return getMarketplaceArrangementFromSearchRpc(brandToken, query, nonNullablePageNumber, nonNullablePageSize)
        }

        // Use manual product retrieval for custom arrangement
        val retrievalProducts = transactor.callPrimaryReadOnly { session ->
            makerProductsRetriever.fetchProducts(session, brandToken)
        }
        val filteredProducts = if (query != null) {
            retrievalProducts.filter { it.matchesMakerProductSearch(query) }
        } else {
            retrievalProducts
        }
        val totalResults = filteredProducts.size.toLong()

        // Product ranking
        val pipeline = BrandPageRankingPipeline(
            listOf(
                BrandPageRankingFunction.activeFirstRankingFunction,
                BrandPageRankingFunction.relativePositionRankingFunction(filteredProducts),
                BrandPageRankingFunction.scoreBoostFunction(),
            ),
        )
        val sortedProducts = filteredProducts.sortedWith(pipeline.toComparator())
        val paginatedProducts = sortedProducts.drop(((nonNullablePageNumber - 1) * nonNullablePageSize).toInt())
            .take(nonNullablePageSize.toInt())
        val productProtos = loadProducts(paginatedProducts)
        return GetMarketplaceArrangementProductsResponse(
            products = toMarketplaceArrangementProducts(productProtos),
            paginationData = PaginationData(
                pageNumber = nonNullablePageNumber,
                pageSize = nonNullablePageSize,
                totalResults = totalResults,
                pageCount = Page.calculatePageCount(totalResults = totalResults, pageSize = nonNullablePageSize),
            ),
        )
    }

    private fun loadProducts(makerProducts: List<MakerProduct>): List<Product> {
        val productTokens = makerProducts.map { it.token!! }
        val protos = getProductsWithOptionPrice(productTokens)
        if (protos.isEmpty()) {
            return listOf()
        }
        val brand = wireCache.getBrand(protos.first().brandToken!!)
        val now = clock.timeAtStartOfDay()
        return if (brand.firstActiveAt == null || brand.isNew(now)) {
            protos
        } else {
            protos.map { product ->
                product.copy(isNew = product.isNewProduct(now))
            }
        }
    }

    private fun getMarketplaceArrangementFromSearchRpc(
        brandToken: Token<BRAND>,
        query: String?,
        pageNumber: Long,
        pageSize: Long,
    ): GetMarketplaceArrangementProductsResponse {
        val response = searchBrandProductsClient.searchBrandProducts(
            caller = Caller.MARKETPLACE_ARRANGEMENT,
            brandToken = brandToken,
            paginationData = RequestPaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
            ),
            query = query,
        )
        val products = getProductsWithOptionPrice(response.productTokens.map { it.id })
        return GetMarketplaceArrangementProductsResponse(
            products = toMarketplaceArrangementProducts(products),
            paginationData = PaginationData(
                pageNumber = response.paginationData.pageNumber,
                pageSize = response.paginationData.pageSize,
                totalResults = response.paginationData.totalResults,
                pageCount = response.paginationData.pageCount,
            ),
        )
    }

    private fun getProductsWithOptionPrice(productTokens: List<String>): List<Product> {
        val products = wireCache.getProducts(productTokens).values.toList()

        // Compute wholesalePrice for each product option
        val productsWithOptionWholesalePrice = products.map { product ->
            product.copy(
                options = product.options.map { option ->
                    if (option.wholesalePrice == null) {
                        option.copy(
                            wholesalePrice = productOptionPriceProvider.get(option)?.wholesalePrice,
                        )
                    } else {
                        option
                    }
                },
            )
        }

        return productsWithOptionWholesalePrice
    }

    private fun toMarketplaceArrangementProducts(products: List<Product>): List<MarketplaceArrangementProduct> {
        return products.map { product ->
            val optionWholesalePrices = product.options.map { it.wholesalePrice }
            MarketplaceArrangementProduct(
                token = product.token,
                name = product.name,
                skuOrMultiple = product.options.singleOrNull { it.brandCode != null }?.brandCode
                    ?: if (product.options.any { it.brandCode != null }) {
                        stringTranslator.get("marketplace_arrangement.sku.multiple")
                    } else {
                        null
                    },
                brandAvailability = product.brandAvailability,
                image = selectProductImage(product),
                createdAt = product.createdAt,
                minOptionWholesalePrice = optionWholesalePrices.minByOrNull { it?.amountCents ?: Long.MAX_VALUE },
                hasMultiplePrices = optionWholesalePrices.mapNotNull { it?.amountCents }.distinct().size > 1,
            )
        }
    }
}

private fun MakerProduct.matchesMakerProductSearch(query: String): Boolean {
    val queryTokens = query.splitByWhitespace()
        .dropLastWhile { it.isEmpty() }
    return queryTokens.all { subQuery ->
        StringUtils.containsIgnoreCase(name, subQuery)
            || brandCodes?.contains(query, ignoreCase = true) == true
    }
}
