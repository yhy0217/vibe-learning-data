package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.LayoutComposerHelper
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutServiceSetting.SIMILAR_PRODUCTS_GRID_PRODUCT_COUNT_260217
import com.faire.layout.selectProductPrimaryImage
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.RpcProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.SearchRecommendedProductsClient
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MIN_SIMILAR_PRODUCTS_COUNT = 5

/**
 * Resolves the product-page "products you might also like" grid: eligibility, the similar-products
 * fetch from other brands, and the image-orientation guidance. Used by
 * [ProductPageSimilarProductsSduiProducerRecommender].
 */
@Singleton
internal class ProductPageSimilarProductsRecommendationService @Inject constructor(
    private val settings: Settings,
    private val env: Env,
    private val layoutComposerHelper: LayoutComposerHelper,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
) {
    data class Grid(
        val rpcProducts: List<RpcProduct>,
        val showVerticalImagery: Boolean,
        val settingsToAssignOnClientView: List<String>,
        val postSlottingCandidateSetId: String?,
    )

    fun resolveGrid(context: LayoutCompilerContext, productContainerDefinition: ProductContainerDefinition?): Grid? {
        if (context.sessionData.isLoggedOut) return null
        val productToken = context.identifier?.toToken<PRODUCT>() ?: return null
        val retailerToken = context.retailerTokenOptional ?: return null
        // do not show similar products carousel in pre-prod environment as there's no recommendation for it
        if (env.isStagingOrPrerelease) return null
        val brandToken = context.product?.brandToken?.toToken<BRAND>() ?: return null

        // hide for previewing retailers or retailers with FD relationships to the brand
        if (layoutComposerHelper.isFaireDirectLinkOrBrandPreviewing()) return null
        if (layoutComposerHelper.hasRelationship(retailerToken, brandToken)) return null

        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        val requestId = context.requestId ?: return null

        val similarProducts = searchRecommendedProductsClient.getSimilarProductsFromOtherBrands(
            retailerToken = retailerToken.id,
            brandToken = brandToken.id,
            requestId = requestId,
            maxNumResults = settings.get(retailerSessionData, SIMILAR_PRODUCTS_GRID_PRODUCT_COUNT_260217),
            anchorProductToken = productToken.id,
            productContainerDefinition = productContainerDefinition,
        )
        val rpcProductsToLayoutProducts = layoutEntitiesProvider
            .getLayoutProductsByRpcProducts(similarProducts.rpcProducts)
            .takeIf { it.size >= MIN_SIMILAR_PRODUCTS_COUNT }
            ?: return null

        return Grid(
            rpcProducts = rpcProductsToLayoutProducts.keys.toList(),
            showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageDiscover(
                images = rpcProductsToLayoutProducts.values.mapNotNull { it.selectProductPrimaryImage() },
            ),
            settingsToAssignOnClientView = similarProducts.settingsToAssignOnView,
            postSlottingCandidateSetId = similarProducts.postSlottingCandidateSetId,
        )
    }

    companion object {
        const val SIMILAR_PRODUCTS_TITLE_STRING_KEY = "layout.api.product.similar-products.shopping-loop.title"
    }
}
