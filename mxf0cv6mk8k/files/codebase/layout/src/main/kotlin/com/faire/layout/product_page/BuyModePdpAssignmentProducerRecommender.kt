package com.faire.layout.product_page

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
import com.faire.proto.data.Component
import com.faire.proto.data.ProductPageLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class BuyModePdpAssignmentProducerRecommender @Inject constructor() :
    ComponentProducerRecommender<BuyModePdpAssignmentData>() {

    @Produces
    fun produces(context: LayoutCompilerContext, buyModeTreatment: BuyModePdpTreatment?): RecommenderData? {
        return produced(context) {
            val request = context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            if (request.isSDUI != true || buyModeTreatment == null) return@produced null

            val actions = BuyModePdpExperimentPolicy.onView(buyModeTreatment)
            if (actions.isEmpty()) return@produced null

            BuyModePdpAssignmentData(onView = actions)
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BuyModePdpAssignmentData,
        batch: TileBatch,
    ): List<Component> {
        return listOf(
            SDUISpacerComponentFactory.buildComponent(
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
                spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = COMPONENT_NAME,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = false,
                    requestId = context.requestId,
                ),
                onView = data.onView,
            ),
        )
    }

    companion object {
        const val COMPONENT_NAME = "pdp_buy_mode_assignment"
    }
}

internal data class BuyModePdpAssignmentData(
    val onView: List<Action>,
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String = BuyModePdpAssignmentProducerRecommender.COMPONENT_NAME
    override val type: ComponentType = ComponentType.NO_OP_LAYOUT_ELEMENT
}
