package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.session.RetailerSessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_page.ProductPageMiniShopLayoutHelper.Companion.MORE_FROM_BRAND_MAX_RESULTS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.SearchRecommendedProductsRequest.ProductRecommendationSurface.PDP_MORE_FROM_BRAND
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.SearchRecommendedProductsClient
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class MoreFromBrandGridProductsFetcher @Inject internal constructor(
    private val productPageLayoutHelper: ProductPageMiniShopLayoutHelper,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val impressionsRecorder: ImpressionsRecorder,
    private val settings: Settings,
) {
    /**
     * Fetches More From Brand grid candidates for the current product page.
     *
     * @param expandCandidatePool When true on the legacy layout helper path (`MFB_SEARCH_MIGRATION_260707` off),
     * enables sparse-Swing personalized backfill and the expanded personalized retrieval pool. Ignored when
     * `MFB_SEARCH_MIGRATION_260707` routes to the search service, which manages its own candidate retrieval.
     */
    fun fetch(
        context: LayoutCompilerContext,
        productContainerDefinition: ProductContainerDefinition?,
        expandCandidatePool: Boolean = false,
    ): List<ProductForEnrichment>? {
        val productToken = context.identifier?.toToken<PRODUCT>() ?: return null
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        val useSearchPath = retailerSessionData != null &&
            settings.get(retailerSessionData, MFB_SEARCH_MIGRATION_260707)

        return if (useSearchPath) {
            fetchFromSearch(context, productToken, productContainerDefinition)
        } else {
            fetchFromHelper(context, productToken, expandCandidatePool)
        }
    }

    private fun fetchFromSearch(
        context: LayoutCompilerContext,
        productToken: Token<PRODUCT>,
        productContainerDefinition: ProductContainerDefinition?,
    ): List<ProductForEnrichment>? {
        val brandToken = context.brand?.token ?: return null
        val response = searchRecommendedProductsClient.getMoreFromBrandProducts(
            retailerToken = context.retailerTokenOptional?.id,
            brandToken = brandToken,
            anchorProductTokens = listOf(productToken.id),
            requestId = context.requestId ?: ImpressionsRecorder.generateRequestId(),
            maxNumResults = MORE_FROM_BRAND_MAX_RESULTS,
            surface = PDP_MORE_FROM_BRAND,
            productContainerDefinition = productContainerDefinition,
        )
        return response.rpcProducts.map { rpcProduct ->
            ProductForEnrichment.fromProto(rpcProduct, postSlottingCandidateSetId = response.postSlottingCandidateSetId)
        }
    }

    private fun fetchFromHelper(
        context: LayoutCompilerContext,
        productToken: Token<PRODUCT>,
        expandCandidatePool: Boolean,
    ): List<ProductForEnrichment> {
        val recommendations = productPageLayoutHelper.searchMoreFromBrandRecommendations(
            productToken = productToken,
            brandToken = context.brand?.token?.toToken(),
            retailerToken = context.retailerTokenOptional,
            requestId = context.requestId,
            maxResults = MORE_FROM_BRAND_MAX_RESULTS,
            expandCandidatePool = expandCandidatePool,
        )
        val candidateSetIdByToken = recommendations.postSlottingCandidateSetIdByProductToken
        return recommendations.productTokens.map { recommendedProductToken ->
            ProductForEnrichment(
                token = recommendedProductToken,
                impressionId = impressionsRecorder.generateImpressionId(),
                postSlottingCandidateSetId = candidateSetIdByToken[recommendedProductToken.id],
            )
        }
    }
}
