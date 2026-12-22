package com.faire.layout.product_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.OnClickEventNames.PDP_REVIEW_SECTION
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.ClientDrivenComponent
import com.faire.proto.data.ClientDrivenComponent.Variant.PDP_PRODUCT_REVIEWS
import com.faire.proto.data.Component
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageReviewElementSduiProducerRecommender @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : ComponentProducerRecommender<ProductPageReviewElementUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val request = context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            if (request.isSDUI != true) return@produced null

            val requestId = context.requestId ?: return@produced null

            ProductPageReviewElementUpdatedData(
                recommenderClassName = getRecommenderClassName(),
                requestId = requestId,
                isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageReviewElementUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val container = SDUIComponentContainerFactory.createContainer(
            componentType = ClientDrivenComponent::class.java.name,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = getHorizontalSpacing(data.isMobileApp),
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = PDP_REVIEW_SECTION,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = data.requestId,
            ),
        )

        return listOf(container.copy(clientDrivenComponent = ClientDrivenComponent(variant = PDP_PRODUCT_REVIEWS)))
    }

    private fun getHorizontalSpacing(isMobileApp: Boolean): SDUIComponentContainerFactory.HorizontalSpacing =
        if (!isMobileApp) {
            SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                ResponsiveSpacing(desktopAndAbove = Spacing.SPACING_NONE, tabletAndAbove = Spacing.R),
            )
        } else {
            SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.SPACING_NONE)
        }
}

internal data class ProductPageReviewElementUpdatedData(
    override val recommenderClassName: String,
    override val onClickEventName: String? = null,
    val requestId: String,
    val isMobileApp: Boolean,
) : RecommenderData {
    override val identifier: String? = null
    override val type: ComponentType? = null
}
