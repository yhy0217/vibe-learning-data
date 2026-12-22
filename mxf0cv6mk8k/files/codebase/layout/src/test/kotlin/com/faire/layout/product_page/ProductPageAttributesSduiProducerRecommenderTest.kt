package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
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
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class ProductPageAttributesSduiProducerRecommenderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()

    init {
        every { actionScopedRequestInformation.getIfInScope() } returns null
    }

    private val recommender = ProductPageAttributesSduiProducerRecommender(
        actionScopedRequestInformation = actionScopedRequestInformation,
    )

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `update returns null when there is no retailer session data`() {
        assertThat(recommender.produces(newContext(retailerToken = null))).isNull()
    }

    @Test
    fun `update returns null when request is not a ProductPageLayoutRequest`() {
        assertThat(recommender.produces(newContext(request = BrandPageLayoutRequest()))).isNull()
    }

    @Test
    fun `update returns null when ProductPageLayoutRequest isSDUI is false`() {
        assertThat(recommender.produces(newContext(request = ProductPageLayoutRequest(isSDUI = false)))).isNull()
    }

    @Test
    fun `update returns null when called from mobile app`() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns true
        }

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `update returns updated data when everything is eligible`() {
        assertThat(recommender.produces(newContext())).isNotNull()
    }

    @Test
    fun `convert returns a single component with logging and container spacing`() {
        val data = ProductPageAttributesUpdatedData()
        val context = newContext(requestId = "req-123")

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        assertThat(component.loggingData?.componentName).isEqualTo("pdp_attributes_section")
        assertThat(component.loggingData?.requestId).isEqualTo("req-123")
        assertThat(component.loggingData?.componentType).isEqualTo(ClientDrivenComponent::class.jvmName)
        assertThat(component.clientDrivenComponent?.variant).isEqualTo(ClientDrivenComponent.Variant.PDP_PRODUCT_ATTRIBUTES)
        assertThat(component.style?.responsiveTopSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
        assertThat(component.style?.responsiveBottomSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
        assertThat(component.style?.responsiveHorizontalSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
    }

    private fun newContext(
        retailerToken: Token<RETAILER>? = this.retailerToken,
        request: Message<*, *>? = ProductPageLayoutRequest(isSDUI = true),
        requestId: String = "req-default",
    ): LayoutCompilerContext {
        val context = TestPdpLayoutCompilerContext(retailerToken)
        context.setRequest(request)
        context.setRequestId(requestId)
        return context
    }

    private class TestPdpLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>?,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData =
            retailerTokenOptional?.let { FakeRetailerSessionData(it) } ?: FakeLoggedOutSessionData
    }
}
