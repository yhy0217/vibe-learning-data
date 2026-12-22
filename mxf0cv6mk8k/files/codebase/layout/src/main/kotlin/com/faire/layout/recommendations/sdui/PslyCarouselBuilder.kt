package com.faire.layout.recommendations.sdui

import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.isMobileClient
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.RecommenderAssignmentComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal interface PslyCarouselData : RecommenderDataWithProductTiles {
    val mainText: String
    val settingToAssignOnClientView: String?
    val hiddenForExperiment: Boolean
    val showSeeMoreCta: Boolean
}

@Singleton
internal class PslyCarouselBuilder @Inject internal constructor(
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val seeMoreCtaBuilder: PslySeeMoreCtaBuilder,
) {
    fun build(
        context: LayoutCompilerContext,
        data: PslyCarouselData,
        batch: TileBatch,
        carouselStyle: (isMobileApp: Boolean) -> SDUICarouselComponentFactory.StyleSpec? = { null },
        componentContainerStyle: (isMobileApp: Boolean) -> SDUIComponentContainerFactory.ComponentContainerStyleSpec? =
            { null },
        wrapComponents: (List<Component>) -> List<Component> = { it },
        subtitle: () -> RecommendationSubtitle? = { null },
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()

        if (data.hiddenForExperiment) {
            val settingToAssign = data.settingToAssignOnClientView ?: return listOf()
            return RecommenderAssignmentComponentFactory.buildAssignmentPlaceholder(
                context = context,
                data = data,
                batch = batch,
                componentName = componentName,
                settingToAssign = settingToAssign,
                genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
            )
        }

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val seeMoreCta = data.takeIf { it.showSeeMoreCta }?.let {
            seeMoreCtaBuilder.build(title = it.mainText, isMobileApp = isMobileApp)
        }

        if (context.convertToLegacyLayoutElementComponents) {
            return wrapComponents(
                listOf(
                    genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                        layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                            context = context,
                            data = data,
                            batch = batch,
                            mainText = data.mainText,
                            placement = BOTTOM,
                            ctaText = seeMoreCta?.text,
                            ctaLink = seeMoreCta?.link,
                            loggingData = ComponentLoggingData(
                                componentContainerDefinition = ComponentContainerDefinitionConverter
                                    .getComponentContainerDefinition(componentName),
                            ),
                            layoutElementDataAssignSettingsOnClientView = listOfNotNull(data.settingToAssignOnClientView),
                        ),
                        requestId = context.requestId,
                    ).toLegacyComponent(),
                ),
            )
        }

        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )

        val explanation = subtitle()
        return wrapComponents(
            productCarouselBuilder.buildProductCarousel(
                context = context,
                data = data,
                batch = batch,
                title = data.mainText,
                subtitle = explanation?.text,
                componentName = componentName,
                componentContainerData = ComponentContainerDefinitionConverter
                    .getProductComponentContainerData(componentName),
                carouselStyle = carouselStyle(isMobileApp),
                componentContainerStyle = componentContainerStyle(isMobileApp),
                ctaButton = seeMoreCta?.let { cta ->
                    seeMoreCtaBuilder.buildButton(
                        cta = cta,
                        isMobile = context.requestInformation.isMobileClient,
                    )
                },
                tileRendering = ProductTileRenderingSpec(
                    renderableTileAdaptor = renderableTileAdaptor,
                ),
                onView = listOfNotNull(data.settingToAssignOnClientView).map {
                    Action(assignSetting = AssignSettingAction(settingName = it))
                } + explanation?.onView.orEmpty(),
            ),
        )
    }
}
