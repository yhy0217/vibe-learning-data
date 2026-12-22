package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.layout.OnClickEventNames.LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.StringTranslator
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.RpcProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DEFAULT_PAGE_SIZE = 70
private const val DEFAULT_PAGE_SIZE_ROBOTS = 6
private const val MIN_RELATED_PRODUCTS = 5
private const val CAROUSEL_TITLE_STRING_KEY = "layout.api.product.similar-products-carousel.title"

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)
private val slowLogger = SlowLogger(logger)

private enum class RemovalReason {
    MISSING_PRODUCT_TOKEN,
    NOT_LOGGED_OUT,
    FAIRE_DIRECT_RELATIONSHIP,
    MISSING_BRAND_TOKEN,
    MISSING_REQUEST_ID,
    SEARCH_TOO_FEW_PRODUCTS,
}

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
class LoggedOutProductPageRelatedProductsRecommendationService @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val faireDirectNonExpiredByUserSessionAndBrandFetcher: FaireDirectNonExpiredByUserSessionAndBrandFetcher,
    private val stringTranslator: StringTranslator,
) {
    data class Carousel(
        val mainText: String,
        val onClickEventName: String,
        val productTokens: List<String>,
        val rpcProducts: List<RpcProduct>,
        val postSlottingCandidateSetId: String?,
    )

    fun resolveCarousel(context: LayoutCompilerContext): Carousel? {
        if (!context.sessionData.isLoggedOut) {
            logCarouselRemoval(RemovalReason.NOT_LOGGED_OUT, context)
            return null
        }
        val productToken = context.identifier?.toToken<PRODUCT>()
        if (productToken == null) {
            logCarouselRemoval(RemovalReason.MISSING_PRODUCT_TOKEN, context)
            return null
        }

        val brandToken = context.product?.brandToken
        if (brandToken == null) {
            logCarouselRemoval(
                reason = RemovalReason.MISSING_BRAND_TOKEN,
                context = context,
                productToken = productToken,
            )
            return null
        }

        val requestId = context.requestId
        if (requestId == null) {
            logCarouselRemoval(
                reason = RemovalReason.MISSING_REQUEST_ID,
                context = context,
                productToken = productToken,
                brandToken = brandToken,
            )
            return null
        }

        if (!context.sessionData.isRobot) {
            val fdBrandRelationship = faireDirectNonExpiredByUserSessionAndBrandFetcher
                .singleNonExpiredByUserSessionAndBrand(
                    userSessionToken = context.sessionData.userSessionToken,
                    brandToken = brandToken.toToken<TokenType.BRAND>(),
                    reason = BrandRelationship.Reason.ELEVATE,
                )
            if (fdBrandRelationship != null && fdBrandRelationship.deleted != true) {
                logCarouselRemoval(
                    reason = RemovalReason.FAIRE_DIRECT_RELATIONSHIP,
                    context = context,
                    productToken = productToken,
                    brandToken = brandToken,
                )
                return null
            }
        }

        val isRobot = sessionDataProvider.get()?.isRobot ?: false
        val pageSize = if (isRobot) DEFAULT_PAGE_SIZE_ROBOTS else DEFAULT_PAGE_SIZE
        val onClickEventName = context.requestInformation.platformId + LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL
        val response = searchRecommendedProductsClient.getSimilarProductsFromOtherBrands(
            brandToken = brandToken,
            requestId = requestId,
            maxNumResults = pageSize,
            anchorProductToken = productToken.id,
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_SIMILAR_PRODUCTS,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
        )
        val rpcProducts = response.rpcProducts
        val productTokenCount = rpcProducts.count { it.token != null }
        if (productTokenCount < MIN_RELATED_PRODUCTS) {
            logCarouselRemoval(
                reason = RemovalReason.SEARCH_TOO_FEW_PRODUCTS,
                context = context,
                productToken = productToken,
                brandToken = brandToken,
                searchResultCount = productTokenCount,
            )
            return null
        }

        return Carousel(
            mainText = stringTranslator.get(CAROUSEL_TITLE_STRING_KEY),
            onClickEventName = onClickEventName,
            productTokens = rpcProducts.mapNotNull { it.token },
            rpcProducts = rpcProducts,
            postSlottingCandidateSetId = response.postSlottingCandidateSetId,
        )
    }

    private fun logCarouselRemoval(
        reason: RemovalReason,
        context: LayoutCompilerContext,
        productToken: Token<PRODUCT>? = context.identifier?.toToken(),
        brandToken: String? = context.product?.brandToken,
        searchResultCount: Int? = null,
    ) {
        slowLogger.info(
            key = "logged-out-pdp-similar-products-removal-${reason.name}",
            messageSupplier = { "Logged out PDP similar products carousel removed" },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    buildMap {
                        put("removalReason", reason.name)
                        productToken?.id?.let { put("productToken", it) }
                        brandToken?.let { put("brandToken", it) }
                        context.requestId?.let { put("requestId", it) }
                        searchResultCount?.let { put("searchResultCount", it) }
                    },
                )
            },
        )
    }
}
