package com.faire.layout.brand_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandForEnrichment
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.recommendations.BrandsWithSimilarAttributesRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class BrandPageBrandsWithSimilarAttributesSduiRecommender @Inject internal constructor(
    private val brandsWithSimilarAttributesService: BrandsWithSimilarAttributesRecommendationService,
    private val brandCarouselBuilder: RecommenderBrandCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val impressionsRecorder: ImpressionsRecorder,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<BrandPageBrandsWithSimilarAttributesUpdatedData>(), BrandPageRecommender {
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
    ): BrandPageBrandsWithSimilarAttributesUpdatedData? {
        if (RetailerSessionData.fromSessionData(context.sessionData) == null) return null

        val retailer = RecommenderRetailer.fromLayoutRetailer(context.retailer ?: return null)
        val platformId = requestInformationProvider.getIfInScope()?.platformId ?: "web"
        val carousel = brandsWithSimilarAttributesService.resolveCarousel(
            brandToken = context.brandPageToken,
            retailer = retailer,
            requestId = context.requestId,
            currentBrand = context.brand ?: return null,
            platformId = platformId,
        ) ?: return null

        return BrandPageBrandsWithSimilarAttributesUpdatedData(
            onClickEventName = carousel.onClickEventName,
            recoveryKeys = carousel.brandTokens.map { BrandForEnrichment(token = it) },
            type = ComponentType.SMALL_MAKER_TILE_CAROUSEL,
            componentContainerDefinition = carousel.componentContainerDefinition,
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageBrandsWithSimilarAttributesUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val title = stringTranslator.get(CAROUSEL_TITLE_STRING_KEY)

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildBrandCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        impressionsRecorder = impressionsRecorder,
                        mainText = title,
                        placement = BOTTOM,
                        platform = null,
                        categoryPageIdentifier = null,
                        retailerIdentifier = null,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = data.componentContainerDefinition,
                        ),
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        val componentContainerData = ComponentContainerDefinitionConverter.toComponentContainerData(componentName)

        return brandCarouselBuilder.buildBrandCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            componentName = componentName,
            componentContainerData = componentContainerData,
        )
    }

    companion object {
        const val CAROUSEL_TITLE_STRING_KEY = "shop_by_attribute.brand_page_carousel.title"
    }
}

data class BrandPageBrandsWithSimilarAttributesUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<BrandForEnrichment>,
    override val type: ComponentType?,
    val componentContainerDefinition: ComponentContainerDefinition? = null,
) : RecommenderDataWithBrandTiles {
    override val identifier: String? = null
}
