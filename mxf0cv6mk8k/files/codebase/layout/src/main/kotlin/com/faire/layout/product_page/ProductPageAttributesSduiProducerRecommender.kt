package com.faire.layout.product_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.OnClickEventNames.PDP_ATTRIBUTES_SECTION
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.ClientDrivenComponent
import com.faire.proto.data.ClientDrivenComponent.Variant.PDP_PRODUCT_ATTRIBUTES
import com.faire.proto.data.Component
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.jvm.jvmName

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class ProductPageAttributesSduiProducerRecommender @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : ComponentProducerRecommender<ProductPageAttributesUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val request = context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            if (request.isSDUI != true) return@produced null

            val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
            if (isMobileApp) return@produced null

            ProductPageAttributesUpdatedData()
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageAttributesUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val container = SDUIComponentContainerFactory.createContainer(
            componentType = ClientDrivenComponent::class.jvmName,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                    responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                ),
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                ),
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = PDP_ATTRIBUTES_SECTION,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
                componentContainerData = null, // Doesn't hold product or brand tiles
            ),
        )

        return listOf(container.copy(clientDrivenComponent = ClientDrivenComponent(variant = PDP_PRODUCT_ATTRIBUTES)))
    }
}

internal data class ProductPageAttributesUpdatedData(
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_ATTRIBUTES
}
