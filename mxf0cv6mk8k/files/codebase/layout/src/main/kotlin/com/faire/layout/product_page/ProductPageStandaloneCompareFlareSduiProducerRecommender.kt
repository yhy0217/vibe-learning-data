package com.faire.layout.product_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.ClientDrivenComponent
import com.faire.proto.data.ClientDrivenComponent.Variant.PDP_STANDALONE_COMPARE_FLARE
import com.faire.proto.data.Component
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutRequest.GridSize.DESKTOP
import com.faire.proto.data.WebClientSize
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.jvm.jvmName
import com.faire.layout.OnClickEventNames.PDP_STANDALONE_COMPARE_FLARE as PDP_STANDALONE_COMPARE_FLARE_COMPONENT_NAME

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageStandaloneCompareFlareSduiProducerRecommender @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : ComponentProducerRecommender<ProductPageStandaloneCompareFlareUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val request = context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            if (request.isSDUI != true || request.gridSize != DESKTOP) return@produced null

            val requestInformation = actionScopedRequestInformation.getIfInScope()
            if (requestInformation?.isWeb != true) return@produced null

            ProductPageStandaloneCompareFlareUpdatedData()
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageStandaloneCompareFlareUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val container = SDUIComponentContainerFactory.createContainer(
            componentType = ClientDrivenComponent::class.jvmName,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = PDP_STANDALONE_COMPARE_FLARE_COMPONENT_NAME,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
            ),
            viewports = listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
        )

        return listOf(
            container.copy(
                clientDrivenComponent = ClientDrivenComponent(
                    variant = PDP_STANDALONE_COMPARE_FLARE,
                ),
            ),
        )
    }
}

internal data class ProductPageStandaloneCompareFlareUpdatedData(
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = null
    override val type: ComponentType? = null
}
