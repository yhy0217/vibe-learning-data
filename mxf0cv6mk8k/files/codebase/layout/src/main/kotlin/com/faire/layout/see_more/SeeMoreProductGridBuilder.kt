package com.faire.layout.see_more

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductGridBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.Spacing
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val SEE_MORE_WEB_GRID_CONTAINER_STYLE =
    SDUIComponentContainerFactory.ComponentContainerStyleSpec(
        contentWidth = ContentWidth.DESKTOP_XLARGE,
    )

private val SEE_MORE_MOBILE_GRID_CONTAINER_STYLE =
    SDUIComponentContainerFactory.ComponentContainerStyleSpec(
        horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(
            Spacing.SPACING_NONE,
        ),
    )

@Singleton
class SeeMoreProductGridBuilder @Inject internal constructor(
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) {
    fun build(
        context: LayoutCompilerContext,
        data: SeeMoreSduiData,
        batch: TileBatch,
        webTitle: () -> String,
    ): List<Component> {
        val isWebPlatform = requestInformationProvider.getIfInScope()?.isWeb == true
        val componentName = data.onClickEventName!!
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
        )
        return productGridBuilder.buildStandardProductGrid(
            context = context,
            data = data,
            batch = batch,
            title = if (isWebPlatform) webTitle() else null,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            componentContainerStyle = if (isWebPlatform) {
                SEE_MORE_WEB_GRID_CONTAINER_STYLE
            } else {
                SEE_MORE_MOBILE_GRID_CONTAINER_STYLE
            },
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
            ),
            isProductListingSurface = true,
        )
    }
}
