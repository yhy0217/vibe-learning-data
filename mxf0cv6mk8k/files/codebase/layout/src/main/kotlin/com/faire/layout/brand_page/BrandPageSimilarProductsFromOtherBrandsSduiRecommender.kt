package com.faire.layout.brand_page

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchRecommendedProductsRequest.ProductRecommendationSurface.LOGGED_OUT_BRAND_PAGE_SPOB
import com.faire.search.SearchRecommendedProductsClient
import com.faire.seo.schema.FeaturedProductTokenDataCRUDService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.LOGGED_OUT_RETAILERS))

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class BrandPageSimilarProductsFromOtherBrandsSduiRecommender @Inject internal constructor(
    private val featuredProductTokenDataCRUDService: FeaturedProductTokenDataCRUDService,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val stringTranslator: StringTranslator,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
) : ComponentProducerRecommender<BrandPageSimilarProductsFromOtherBrandsUpdatedData>(), BrandPageRecommender {
    override val config = RecommenderConfig(
        minTileOverride = MIN_SIMILAR_PRODUCTS,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        carouselGate: BrandPageCarouselGate,
    ): RecommenderData? = carouselGate.produced(
        recommender = this,
        context = context,
    ) {
        resolveUpdatedData(context)
    }

    internal fun resolveUpdatedData(
        context: LayoutCompilerContext,
    ): BrandPageSimilarProductsFromOtherBrandsUpdatedData? {
        if (!context.sessionData.isLoggedOut) return null

        val brandToken = context.brandPageToken
        val featuredProductTokens = featuredProductTokenDataCRUDService.get(listOf(brandToken))[brandToken]
            .orEmpty()
            .take(MAX_ANCHOR_PRODUCTS)
        if (featuredProductTokens.isEmpty()) return null

        val requestId = context.requestId ?: return null
        val rpcProducts = searchRecommendedProductsClient.getMoreLikeTheseProducts(
            anchorProductTokens = featuredProductTokens.map { it.id },
            excludedBrandToken = brandToken.id,
            requestId = requestId,
            paginationData = RequestPaginationData(
                pageNumber = 1,
                pageSize = MAX_NUM_RESULTS.toLong(),
            ),
            surface = LOGGED_OUT_BRAND_PAGE_SPOB,
            productContainerDefinition = ComponentContainerDefinitionConverter
                .getComponentContainerDefinition(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL)
                ?.productContainerDefinition,
        ).rpcProducts
        if (rpcProducts.size < MIN_SIMILAR_PRODUCTS) {
            slowLogger.warn(
                key = "brand-page-similar-products-below-minimum",
                messageSupplier = { "Too few similar products from other brands to show the carousel" },
            ) {
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "similarProductCount" to rpcProducts.size,
                    "minSimilarProducts" to MIN_SIMILAR_PRODUCTS,
                    "anchorProductCount" to featuredProductTokens.size,
                )
            }
            return null
        }

        return BrandPageSimilarProductsFromOtherBrandsUpdatedData(
            onClickEventName = LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL,
            mainText = stringTranslator.get(TITLE_STRING_KEY),
            recoveryKeys = rpcProducts.map { ProductForEnrichment.fromProto(it) },
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageSimilarProductsFromOtherBrandsUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName!!

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = data.mainText,
                        placement = BOTTOM,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(componentName),
                        ),
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = data.mainText,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            // Logged-out only, and no logged-out renderable tile rollout covers this carousel yet.
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        )
    }

    companion object {
        internal const val TITLE_STRING_KEY = "layout.api.product.similar-products-carousel.title"
        internal const val MIN_SIMILAR_PRODUCTS = 5
        internal const val MAX_ANCHOR_PRODUCTS = 5
        internal const val MAX_NUM_RESULTS = 20
    }
}

data class BrandPageSimilarProductsFromOtherBrandsUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    val mainText: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}
