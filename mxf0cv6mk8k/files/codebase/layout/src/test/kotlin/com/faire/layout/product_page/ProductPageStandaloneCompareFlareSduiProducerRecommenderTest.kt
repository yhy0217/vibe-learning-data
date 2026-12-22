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
import com.faire.proto.data.ProductPageLayoutRequest.GridSize.DESKTOP
import com.faire.proto.data.ProductPageLayoutRequest.GridSize.MOBILE
import com.faire.proto.data.WebClientSize
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageStandaloneCompareFlareSduiProducerRecommenderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val recommender = ProductPageStandaloneCompareFlareSduiProducerRecommender(
        actionScopedRequestInformation = actionScopedRequestInformation,
    )

    @Test
    fun `update returns null when request is not a ProductPageLayoutRequest`() {
        stubWebRequest()

        assertThat(recommender.produces(newContext(request = BrandPageLayoutRequest()))).isNull()
    }

    @Test
    fun `update returns null when request is not SDUI`() {
        stubWebRequest()
        val request = ProductPageLayoutRequest(
            isSDUI = false,
            gridSize = DESKTOP,
        )

        assertThat(recommender.produces(newContext(request = request))).isNull()
    }

    @Test
    fun `update returns null for a mobile viewport`() {
        stubWebRequest()
        val request = ProductPageLayoutRequest(
            isSDUI = true,
            gridSize = MOBILE,
        )

        assertThat(recommender.produces(newContext(request = request))).isNull()
    }

    @Test
    fun `update returns null when the viewport is missing`() {
        stubWebRequest()
        val request = ProductPageLayoutRequest(isSDUI = true)

        assertThat(recommender.produces(newContext(request = request))).isNull()
    }

    @Test
    fun `update returns null for a mobile app`() {
        stubMobileAppRequest()

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `update returns null when request information is unavailable`() {
        every { actionScopedRequestInformation.getIfInScope() } returns null

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `update returns data for desktop web`() {
        stubWebRequest()

        assertThat(recommender.produces(newContext())).isNotNull()
    }

    @Test
    fun `convert returns the desktop standalone compare placeholder`() {
        val context = newContext(requestId = "req-123")

        val component = recommender.convert(
            context = context,
            data = ProductPageStandaloneCompareFlareUpdatedData(),
            batch = TileBatch.EMPTY,
        ).single()
        val loggingData = component.loggingData!!

        with(component) {
            assertThat(viewports).containsExactly(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
            assertThat(clientDrivenComponent!!.variant)
                .isEqualTo(ClientDrivenComponent.Variant.PDP_STANDALONE_COMPARE_FLARE)
        }
        with(loggingData) {
            assertThat(componentName).isEqualTo("pdp_standalone_compare_flare")
            assertThat(componentType).isEqualTo(ClientDrivenComponent::class.jvmName)
            assertThat(requestId).isEqualTo("req-123")
        }
    }

    private fun stubWebRequest() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isWeb } returns true
        }
    }

    private fun stubMobileAppRequest() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isWeb } returns false
        }
    }

    private fun newContext(
        request: Message<*, *>? = ProductPageLayoutRequest(
            isSDUI = true,
            gridSize = DESKTOP,
        ),
        requestId: String = "req-default",
    ): LayoutCompilerContext {
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = FakeLoggedOutSessionData
        }
        context.setRequest(request)
        context.setRequestId(requestId)
        return context
    }
}
