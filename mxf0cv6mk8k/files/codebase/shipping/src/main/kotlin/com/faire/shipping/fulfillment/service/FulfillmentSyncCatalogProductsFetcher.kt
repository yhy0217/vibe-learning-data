package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val LIST_PRODUCTS_BRAND_PAGE_SIZE = 250

// The Catalogs ListProducts endpoint rejects requests with more than 100 product tokens, so lookups must be
// chunked. The response is also paginated (default page size 50, capped at 250): if a chunk has more products
// than the page size, the extras spill onto later pages reached via nextPageToken. We set pageSize to the chunk
// size so each <=100-token chunk always comes back in a single page and we never need to follow nextPageToken.
private const val LIST_PRODUCTS_TOKEN_CHUNK_SIZE = 100

/** Loads non-deleted catalog products from Catalogs ListProducts, for a whole brand or a set of product tokens. */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncCatalogProductsFetcher @Inject constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
) {
    fun fetchNonDeletedForBrand(brandTokenId: String): List<Product> {
        val products = mutableListOf<Product>()
        var pageToken: String? = null
        do {
            val response = catalogsServiceClient.listProducts(
                ListProductsRequest(
                    brandToken = brandTokenId,
                    pageSize = LIST_PRODUCTS_BRAND_PAGE_SIZE,
                    pageToken = pageToken,
                ),
            )
            products.addAll(response.products)
            pageToken = response.nextPageToken
        } while (!pageToken.isNullOrEmpty())

        return products.filter { it.lifecycleState != LifecycleState.SOFT_DELETED }
    }

    fun fetchNonDeletedByTokens(brandToken: Token<BRAND>, productTokens: Collection<Token<PRODUCT>>): List<Product> {
        return productTokens
            .asSequence()
            .chunked(LIST_PRODUCTS_TOKEN_CHUNK_SIZE)
            .flatMap { chunk ->
                catalogsServiceClient.listProducts(
                    ListProductsRequest(
                        brandToken = brandToken.id,
                        productTokens = chunk.map { it.id },
                        pageSize = LIST_PRODUCTS_TOKEN_CHUNK_SIZE,
                    ),
                ).products.asSequence()
            }
            .filter { it.lifecycleState != LifecycleState.SOFT_DELETED }
            .toList()
    }
}
