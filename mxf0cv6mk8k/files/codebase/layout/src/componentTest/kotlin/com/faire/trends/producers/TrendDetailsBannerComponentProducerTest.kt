package com.faire.trends.producers

import com.faire.common.Token
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.layout.CoreLayoutModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.OnClickEventNames.TRENDS_DETAILS_PAGE_BANNER
import com.faire.layout.TestActionScopedLayoutRetailerModule
import com.faire.proto.data.Image
import com.faire.proto.data.SplitImageBannerComponent
import com.faire.proto.data.SplitImageBannerComponent.BackgroundVariant
import com.faire.proto.data.SplitImageBannerComponent.ImageSize
import com.faire.proto.data.SplitImageBannerComponent.MinHeight
import com.faire.proto.slate.foundations.Color
import com.faire.trends.Trend
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.TRENDS)
internal class TrendDetailsBannerComponentProducerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                LayoutComponentTestModule(
                    installSettingsModules = true,
                ),
            )
            install(CoreLayoutModule)
            install(TestActionScopedLayoutRetailerModule)
            install(TestStringTranslatorModule)
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(TestSessionDataProviderModule())
        }
    }

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var trendDetailsBannerComponentProducer: TrendDetailsBannerComponentProducer

    @Test
    fun `mobile produces splitImageBannerComponent`() {
        actionScopedRequestInformationProvider.asMobileClient(enterActionScope = true) {
            val component = trendDetailsBannerComponentProducer.produces("requestId", createTrend())!!
            assertThat(component.splitImageBannerComponent).isNotNull()
            assertThat(component.bannerComponent).isNull()
            assertThat(component.id).isNotNull()
            with(component.splitImageBannerComponent!!) {
                assertThat(title).isEqualTo("Test trend")
                assertThat(mobileImageUrl).isEqualTo("fakeUrl")
                assertThat(tabletImageUrl).isEqualTo("fakeUrl")
                assertThat(backgroundColor!!.slateColor).isEqualTo(Color.EXPRESSIVE_SURFACE_ORANGE)
                assertThat(cta).isNull()
                assertThat(responsiveDescription).isNull()
                assertThat(variant).isEqualTo(BackgroundVariant.LIGHT_MODE)
                assertThat(imageSize).isEqualTo(ImageSize.TWO_FIFTHS)
                assertThat(minHeight).isEqualTo(MinHeight.MEDIUM)
            }
            assertThat(component.isRequiredForInteractivity).isFalse()
        }
    }

    @Test
    fun `web produces splitImageBannerComponent`() {
        actionScopedRequestInformationProvider.asWebBrowser(enterActionScope = true) {
            val component = trendDetailsBannerComponentProducer.produces("requestId", createTrend())!!
            assertThat(component.splitImageBannerComponent).isNotNull()
            assertThat(component.bannerComponent).isNull()
            assertThat(component.id).isNotNull()
            with(component.splitImageBannerComponent!!) {
                assertThat(title).isEqualTo("Test trend")
                assertThat(mobileImageUrl).isEqualTo("fakeUrl")
                assertThat(tabletImageUrl).isEqualTo("fakeUrl")
                assertThat(backgroundColor!!.slateColor).isEqualTo(Color.EXPRESSIVE_SURFACE_ORANGE)
                assertThat(cta).isNull()
                assertThat(responsiveDescription).isNull()
                assertThat(variant).isEqualTo(BackgroundVariant.LIGHT_MODE)
                assertThat(imageSize).isEqualTo(ImageSize.TWO_FIFTHS)
                assertThat(minHeight).isEqualTo(MinHeight.MEDIUM)
            }
            assertThat(component.isRequiredForInteractivity).isFalse()
        }
    }

    @Test
    fun `component has expected logging data`() {
        with(trendDetailsBannerComponentProducer.produces("requestId", createTrend())!!.loggingData!!) {
            assertThat(requestId).isEqualTo("requestId")
            assertThat(componentType).isEqualTo(SplitImageBannerComponent::class.java.name)
            assertThat(componentName).isEqualTo(TRENDS_DETAILS_PAGE_BANNER)
        }
    }

    private fun createTrend(): Trend {
        return Trend(
            token = Token.generate(),
            title = "Test trend",
            description = "Test description",
            headerImage = Image(url = "fakeUrl"),
            productTokens = listOf(),
        )
    }
}
