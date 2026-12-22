package com.faire.catalogs.client.fake

import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceSearchWebBridgeProductsBlockingServer
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest.WebBridgeProductSortBy
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcResponse
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import javax.annotation.concurrent.ThreadSafe

@ThreadSafe
@Singleton
class FakeCatalogsRPCServiceSearchWebBridgeProductsBlockingServer @Inject internal constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceSearchWebBridgeProductsBlockingServer, ResettableFake {

    private val optionsByBrand = ConcurrentHashMap<String, MutableList<ProductOptionEntry>>()

    override fun reset() {
        optionsByBrand.clear()
    }

    override fun SearchWebBridgeProducts(
        request: SearchWebBridgeProductsRpcRequest,
    ): SearchWebBridgeProductsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::SearchWebBridgeProducts, request)

        val entries = optionsByBrand[request.brandToken] ?: listOf()

        var products = entries
            .groupBy { it.pageToken }
            .map { (pageToken, options) ->
                val first = options.first()
                SearchWebBridgeProductsRpcResponse.WebBridgeProduct(
                    pageToken = pageToken,
                    title = first.title,
                    description = first.description,
                    categories = first.categories,
                    url = first.url,
                    heroImageUrl = first.heroImageUrl,
                    options = options.map { it.option },
                )
            }

        val query = request.query?.takeIf { it.isNotBlank() }
        if (query != null) {
            products = products.filter { it.title?.contains(query, ignoreCase = true) == true }
        }

        products = when (request.sortBy) {
            WebBridgeProductSortBy.TITLE_DESC -> products.sortedWith(
                compareByDescending<SearchWebBridgeProductsRpcResponse.WebBridgeProduct> { it.title?.lowercase() }
                    .thenBy { it.pageToken },
            )
            WebBridgeProductSortBy.BEST_SELLER_FIRST -> products.sortedWith(
                compareByDescending<SearchWebBridgeProductsRpcResponse.WebBridgeProduct> { product ->
                    product.options.any { it.bestSellerOrNewProduct == true }
                }.thenBy { it.title?.lowercase() }
                    .thenBy { it.pageToken },
            )
            WebBridgeProductSortBy.TITLE_ASC,
            WebBridgeProductSortBy.WEB_BRIDGE_PRODUCT_SORT_BY_UNKNOWN,
            WebBridgeProductSortBy.NEWEST_FIRST,
            WebBridgeProductSortBy.CONFIDENCE_DESC,
            WebBridgeProductSortBy.RTL_RANKING_ASC,
            WebBridgeProductSortBy.MOST_RELEVANT,
            WebBridgeProductSortBy.SCRAPED_AT_ASC,
            WebBridgeProductSortBy.SCRAPED_AT_DESC,
            null,
            -> products.sortedWith(
                compareBy<SearchWebBridgeProductsRpcResponse.WebBridgeProduct> { it.title?.lowercase() }
                    .thenBy { it.pageToken },
            )
        }

        val totalHits = products.size.toLong()

        val from = request.from ?: 0
        val pageSize = request.pageSize ?: 20
        products = products.drop(from).take(pageSize)

        return SearchWebBridgeProductsRpcResponse(products = products, totalHits = totalHits)
    }

    fun addProductOption(
        brandToken: String,
        pageToken: String,
        title: String,
        description: String? = null,
        categories: List<String> = listOf(),
        url: String? = null,
        heroImageUrl: String? = null,
        option: SearchWebBridgeProductsRpcResponse.WebBridgeProductOption,
    ) {
        optionsByBrand.getOrPut(brandToken) { mutableListOf() }
            .add(
                ProductOptionEntry(
                    pageToken = pageToken,
                    title = title,
                    description = description,
                    categories = categories,
                    url = url,
                    heroImageUrl = heroImageUrl,
                    option = option,
                ),
            )
    }

    fun clear() {
        optionsByBrand.clear()
    }

    private data class ProductOptionEntry(
        val pageToken: String,
        val title: String,
        val description: String?,
        val categories: List<String>,
        val url: String?,
        val heroImageUrl: String?,
        val option: SearchWebBridgeProductsRpcResponse.WebBridgeProductOption,
    )
}
