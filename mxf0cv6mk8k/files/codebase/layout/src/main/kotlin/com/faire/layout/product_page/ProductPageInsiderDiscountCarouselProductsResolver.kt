package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.selectProductPrimaryImage
import com.faire.proto.data.RpcProduct
import com.faire.search.SearchRecommendedProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MIN_INSIDER_DISCOUNT_CAROUSEL_PRODUCTS = 5
private const val MAX_INSIDER_DISCOUNT_CAROUSEL_PRODUCTS = 30

@Singleton
internal class ProductPageInsiderDiscountCarouselProductsResolver @Inject constructor(
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
) {
    fun resolveCarouselProducts(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        requestId: String,
    ): InsiderDiscountCarouselProducts? {
        val response = searchRecommendedProductsClient.getMaooCarouselProducts(
            retailerToken = retailerToken.id,
            brandToken = brandToken.id,
            anchorProductToken = productToken.id,
            requestId = requestId,
            maxNumResults = MAX_INSIDER_DISCOUNT_CAROUSEL_PRODUCTS,
        )
        val layoutProductsByRpcProduct = layoutEntitiesProvider
            .getLayoutProductsByRpcProducts(response.rpcProducts)
            .takeIf { it.size >= MIN_INSIDER_DISCOUNT_CAROUSEL_PRODUCTS }
            ?: return null

        val showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageDiscover(
            images = layoutProductsByRpcProduct.values.mapNotNull { it.selectProductPrimaryImage() },
        )

        return InsiderDiscountCarouselProducts(
            recoveryKeys = layoutProductsByRpcProduct.keys.toList(),
            showVerticalImagery = showVerticalImagery.takeIf { it },
        )
    }

    data class InsiderDiscountCarouselProducts(
        val recoveryKeys: List<RpcProduct>,
        val showVerticalImagery: Boolean?,
    )
}
