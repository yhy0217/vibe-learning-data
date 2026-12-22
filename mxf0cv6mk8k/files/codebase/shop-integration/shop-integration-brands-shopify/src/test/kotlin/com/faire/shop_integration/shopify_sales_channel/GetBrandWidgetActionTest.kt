package com.faire.shop_integration.shopify_sales_channel

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.proto.GetBrandWidgetInfoResponse
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import com.faire.shop_integration.faire.BrandWidgetClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GetBrandWidgetActionTest {
    private val brandToken = Token.generate<BRAND>()
    private val brandWidgetClient = mockk<BrandWidgetClient>()
    private val brandLinkScoping = mockk<BrandLinkScoping> {
        every { faireBrandToken } returns brandToken
    }
    private val action = GetBrandWidgetAction(brandWidgetClient, brandLinkScoping)

    @Test
    fun `get brand widget token, name and status`() {
        every { brandWidgetClient.getBrandWidgetInfo(brandToken) } returns GetBrandWidgetInfoResponse(
            brandWidgetToken = "bw_configurable",
            brandName = "Wholesale Brand",
            widgetStatus = ConfigurableWidgetStatus.ADDED_TO_SITE,
        )

        val response = action.getBrandWidget()

        assertThat(response.widgetToken).isEqualTo("bw_configurable")
        assertThat(response.brandName).isEqualTo("Wholesale Brand")
        assertThat(response.widgetStatus).isEqualTo(ConfigurableWidgetStatus.ADDED_TO_SITE)
        assertThat(response.brandToken).isEqualTo(brandToken.id)
    }

    @Test
    fun `widget token is unset when the brand has no configurable widget`() {
        every { brandWidgetClient.getBrandWidgetInfo(brandToken) } returns GetBrandWidgetInfoResponse(
            brandName = "Wholesale Brand",
            widgetStatus = ConfigurableWidgetStatus.NOT_ADDED,
        )

        val response = action.getBrandWidget()

        assertThat(response.widgetToken).isNull()
        assertThat(response.widgetStatus).isEqualTo(ConfigurableWidgetStatus.NOT_ADDED)
    }

    @Test
    fun `looks up the widget of the brand linked to the shop`() {
        every { brandWidgetClient.getBrandWidgetInfo(brandToken) } returns GetBrandWidgetInfoResponse()

        action.getBrandWidget()

        verify(exactly = 1) { brandWidgetClient.getBrandWidgetInfo(brandToken) }
    }

    @Test
    fun `responds with not found when the brand has no configurator access`() {
        every { brandWidgetClient.getBrandWidgetInfo(brandToken) } throws
            notFound("Brand not found")

        assertThatThrownBy { action.getBrandWidget() }
            .isNotFound("Brand not found")
    }
}
