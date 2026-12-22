package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MORE_FROM_BRAND_GRID_MIN_PRODUCTS = 1

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
class LoggedOutProductPageMoreFromBrandRecommender @Inject internal constructor(
    private val moreFromBrandGridProductsFetcher: MoreFromBrandGridProductsFetcher,
    private val gridTarget: MiniShopGridTarget,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
) : ComponentProducerRecommender<LoggedOutProductPageMoreFromBrandData>() {

    override val config = RecommenderConfig(
        minTileOverride = MORE_FROM_BRAND_GRID_MIN_PRODUCTS,
        badgeRenderingConfigOverride = EVALUATE,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            val products = moreFromBrandGridProductsFetcher.fetch(
                context = context,
                productContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition("${context.requestInformation.platformId}$PDP_MORE_FROM_MAKER")
                    ?.productContainerDefinition,
            ) ?: return@produced null
            if (products.isEmpty()) return@produced null

            val showVerticalImagery = context.brand?.token?.toToken<BRAND>()?.let { brandToken ->
                shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)
            } ?: false

            LoggedOutProductPageMoreFromBrandData(
                recommenderClassName = getRecommenderClassName(),
                recoveryKeys = products,
                platformId = context.requestInformation.platformId,
                showVerticalImagery = if (showVerticalImagery) true else null,
            )
        }
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: LoggedOutProductPageMoreFromBrandData,
        allRecommenderData: List<RecommenderData>,
    ): LoggedOutProductPageMoreFromBrandData? {
        val gridProducts = ownData.effectiveProducts(context)
            .distinctBy { it.token }
            .take(gridTarget.size(context))
        if (gridProducts.isEmpty()) return null
        return ownData.copy(recoveryKeys = gridProducts)
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: LoggedOutProductPageMoreFromBrandData,
        batch: TileBatch,
    ): List<Component> {
        val layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
            context = context,
            data = data,
            batch = batch,
            mainText = null,
            placement = null,
            type = LayoutElement.Type.LARGE_PRODUCT_GRID,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition(data.onClickEventName),
            ),
            onClickEventName = data.onClickEventName,
            retailerIdentifier = context.retailerTokenOptional?.id,
            layoutElementDataAssignSettingsOnClientView = listOf(MFB_SEARCH_MIGRATION_260707.name),
        ).copy(
            impressionPathOverride = context.identifier?.let { "/api/product/$it/more-from-brand" },
            showVerticalImagery = null,
        )

        return listOf(
            genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                layoutElement = layoutElement,
                requestId = context.requestId,
            ).toLegacyComponent(),
        )
    }
}

data class LoggedOutProductPageMoreFromBrandData(
    override val recommenderClassName: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    val platformId: String,
    override val showVerticalImagery: Boolean?,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.LARGE_PRODUCT_GRID

    override val onClickEventName: String
        get() = "$platformId$PDP_MORE_FROM_MAKER"
}
