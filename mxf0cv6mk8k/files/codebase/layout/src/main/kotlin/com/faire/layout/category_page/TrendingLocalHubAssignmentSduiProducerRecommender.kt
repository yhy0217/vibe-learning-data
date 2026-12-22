package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.TRENDING_PRODUCTS
import com.faire.category.navigation.NavigationTreeSetting.TRENDING_LOCAL_C2_C3_VISIBILITY_261117
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.ViewLayoutPlacement
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val ASSIGNMENT_COMPONENT_NAME = "TRENDING_LOCAL_C2_C3_ASSIGNMENT"

private val HUB_PATH_IDENTIFIERS = setOf(TRENDING_PRODUCTS, LOCAL_PRODUCTS)

@Singleton
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class TrendingLocalHubAssignmentSduiProducerRecommender @Inject internal constructor() :
    ComponentProducerRecommender<TrendingLocalHubAssignmentData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return@produced null
            if (request.viewLayoutPlacement == ViewLayoutPlacement.FPS) return@produced null
            if (request.pathIdentifier !in HUB_PATH_IDENTIFIERS) return@produced null
            context.retailerTokenOptional ?: return@produced null
            TrendingLocalHubAssignmentData()
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: TrendingLocalHubAssignmentData,
        batch: TileBatch,
    ): List<Component> {
        return listOf(
            SDUISpacerComponentFactory.buildComponent(
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
                spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = ASSIGNMENT_COMPONENT_NAME,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = false,
                    requestId = context.requestId,
                    componentContainerData = null,
                ),
                onView = listOf(
                    Action(
                        assignSetting = AssignSettingAction(
                            settingName = TRENDING_LOCAL_C2_C3_VISIBILITY_261117.name,
                        ),
                    ),
                ),
            ),
        )
    }
}

internal data class TrendingLocalHubAssignmentData(
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = ASSIGNMENT_COMPONENT_NAME
    override val type: ComponentType? = ComponentType.NO_OP_LAYOUT_ELEMENT
}
