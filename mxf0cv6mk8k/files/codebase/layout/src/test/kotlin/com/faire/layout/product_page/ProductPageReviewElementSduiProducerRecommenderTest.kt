package com.faire.layout.product_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.ClientDrivenComponent
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageReviewElementSduiProducerRecommenderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()

    private val recommender = ProductPageReviewElementSduiProducerRecommender(
        actionScopedRequestInformation = actionScopedRequestInformation,
    )

    @Test
    fun `update returns null when request is not a ProductPageLayoutRequest`() {
        assertThat(recommender.produces(newContext(request = BrandPageLayoutRequest()))).isNull()
    }

    @Test
    fun `update returns null when ProductPageLayoutRequest isSDUI is false`() {
        assertThat(recommender.produces(newContext(request = ProductPageLayoutRequest(isSDUI = false)))).isNull()
    }

    @Test
    fun `update returns null when requestId is missing`() {
        assertThat(recommender.produces(newContext(requestId = null))).isNull()
    }

    @Test
    fun `update returns updated data on the happy path`() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk { every { isMobileApp } returns true }

        val data = recommender.produces(newContext(requestId = "req-1")) as ProductPageReviewElementUpdatedData

        assertThat(data.recommenderClassName).isEqualTo("ProductPageReviewElementSduiProducerRecommender")
        assertThat(data.requestId).isEqualTo("req-1")
        assertThat(data.isMobileApp).isTrue()
    }

    @Test
    fun `convert applies responsive spacing on desktop`() {
        val data = ProductPageReviewElementUpdatedData(
            recommenderClassName = "ProductPageReviewElementSduiProducerRecommender",
            requestId = "req-1",
            isMobileApp = false,
        )

        val component = recommender.convert(newContext(), data, TileBatch.EMPTY).single()

        assertThat(component.style!!.responsiveHorizontalSpacing).isEqualTo(
            ResponsiveSpacing(desktopAndAbove = Spacing.SPACING_NONE, tabletAndAbove = Spacing.R),
        )
        assertThat(component.clientDrivenComponent!!.variant).isEqualTo(ClientDrivenComponent.Variant.PDP_PRODUCT_REVIEWS)
        assertThat(component.loggingData!!.requestId).isEqualTo("req-1")
        assertThat(component.loggingData!!.componentName).isEqualTo("pdp_review_section")
    }

    @Test
    fun `convert applies plain horizontal spacing on mobile app`() {
        val data = ProductPageReviewElementUpdatedData(
            recommenderClassName = "ProductPageReviewElementSduiProducerRecommender",
            requestId = "req-1",
            isMobileApp = true,
        )

        val component = recommender.convert(newContext(), data, TileBatch.EMPTY).single()

        assertThat(component.style!!.horizontalSpacing).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.style!!.responsiveHorizontalSpacing).isNull()
    }

    private fun newContext(
        request: Message<*, *>? = ProductPageLayoutRequest(isSDUI = true),
        requestId: String? = "req-default",
    ): LayoutCompilerContext {
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = FakeLoggedOutSessionData
        }
        context.setRequest(request)
        if (requestId != null) context.setRequestId(requestId)
        return context
    }
}
