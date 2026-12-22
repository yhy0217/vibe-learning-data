package com.faire.layout.brand_page

import com.faire.core.http.executeCatching
import com.faire.proto.data.BrandRecommendationSurface
import com.faire.proto.data.Image
import com.faire.proto.data.SearchRecommendedBrandsRequest
import com.faire.proto.data.SearchRecommendedBrandsWithProductsRequest
import com.faire.proto.data.SearchServiceClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Wrapper for the generated SearchServiceClient created specifically for brand recommendations.
 *
 * @NOTE If you are utilizing this client or any wrapper client of [SearchServiceClient] for a new search use case,
 * then please message in #search-service with details about it's usage
 */
@Singleton
internal class SearchRecommendedBrandsClient @Inject constructor(
    private val searchServiceClient: SearchServiceClient,
) {
    data class BrandRecommendationResponse(
        val requestId: String,
        val brandTokens: List<String> = listOf(),
    )

    data class BrandsWithProductsRecommendationResponse(
        val requestId: String,
        val brands: List<BrandWithProducts> = listOf(),
    )

    data class BrandWithProducts(
        val brandToken: String,
        val products: List<BrandProduct>,
    )

    data class BrandProduct(
        val productToken: String,
        val image: Image?,
    )

    /**
     * Get brand recommendations for the "Brands You May Like" surface on the brand page.
     *
     * @param brandTokens The anchor brand tokens (e.g. the source brand on the brand page).
     * @param retailerToken OPTIONAL - The retailer token to use for the request. Null for logged-outs.
     * @param requestId The request ID to use for the request.
     * @param maxNumResults The maximum number of results to return.
     */
    fun getBrandPageBrandsYouMayLike(
        brandTokens: List<String>,
        retailerToken: String? = null,
        requestId: String,
        maxNumResults: Int,
    ): BrandRecommendationResponse {
        val request = SearchRecommendedBrandsRequest(
            brandTokens = brandTokens,
            retailerToken = retailerToken,
            maxNumResults = maxNumResults,
            requestId = requestId,
            surface = BrandRecommendationSurface.BRAND_PAGE_BRANDS_YOU_MAY_LIKE,
        )
        val response = searchServiceClient.SearchRecommendedBrands().executeCatching(request).getOrThrow()
        return BrandRecommendationResponse(
            requestId = response.requestId!!,
            brandTokens = response.brandTokens,
        )
    }

    /**
     * Get brand recommendations for the "Brands You May Like" surface on the brand page together with each brand's top
     * products. Brands with fewer than [minProductsPerBrand] products are not returned.
     *
     * @param brandTokens The anchor brand tokens (e.g. the source brand on the brand page).
     * @param retailerToken The retailer token to use for the request.
     * @param requestId The request ID to use for the request.
     * @param maxNumResults The maximum number of brands to return.
     * @param maxProductsPerBrand The maximum number of products to return per brand.
     * @param minProductsPerBrand The minimum number of products a returned brand must have.
     */
    fun getBrandPageBrandsYouMayLikeWithProducts(
        brandTokens: List<String>,
        retailerToken: String,
        requestId: String,
        maxNumResults: Int,
        maxProductsPerBrand: Int,
        minProductsPerBrand: Int,
    ): BrandsWithProductsRecommendationResponse {
        val request = SearchRecommendedBrandsWithProductsRequest(
            brandTokens = brandTokens,
            retailerToken = retailerToken,
            maxNumResults = maxNumResults,
            requestId = requestId,
            surface = BrandRecommendationSurface.BRAND_PAGE_BRANDS_YOU_MAY_LIKE,
            maxProductsPerBrand = maxProductsPerBrand,
            minProductsPerBrand = minProductsPerBrand,
        )
        val response = searchServiceClient.SearchRecommendedBrandsWithProducts().executeCatching(request).getOrThrow()
        return BrandsWithProductsRecommendationResponse(
            requestId = response.requestId!!,
            brands = response.brands.mapNotNull { brand ->
                BrandWithProducts(
                    brandToken = brand.brandToken ?: return@mapNotNull null,
                    products = brand.products.mapNotNull { product ->
                        BrandProduct(
                            productToken = product.productToken ?: return@mapNotNull null,
                            image = product.image,
                        )
                    },
                )
            },
        )
    }
}
