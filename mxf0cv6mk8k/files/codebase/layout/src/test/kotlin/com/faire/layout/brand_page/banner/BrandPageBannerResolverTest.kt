package com.faire.layout.brand_page.banner

import com.faire.brand_view.BrandViewBannerResponse
import com.faire.brand_view.BrandViewBannerResponse.Surface
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_LAYOUT_VACATION_BANNER_261214
import com.faire.layout.brand_page.metrics.BrandPageBannerRequestMetric
import com.faire.layout.brand_page.metrics.BrandPageBannerRequestMetric.Labels
import com.faire.layout.proximity_insight.BrandPageProximityInsightBannerFetcher
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val PROXIMITY_BANNER = BrandViewBannerResponse(
    bannerMessage = "Be the first to stock this brand in your area.",
    analyticsIdentifier = "proximityInsight",
)

private val VACATION_BANNER = BrandViewBannerResponse(
    bannerMessage = "Sunhouse Ceramics is currently paused until Jan 20, 2027",
    analyticsIdentifier = "brandOnPause",
)

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@ExtendWith(TestMetricsExtension::class)
internal class BrandPageBannerResolverTest {
    private val brandToken = Token.generate<BRAND>()
    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())

    private val layoutVacationBannerFetcher = mockk<LayoutVacationBannerFetcher>()
    private val brandPageProximityInsightBannerFetcher = mockk<BrandPageProximityInsightBannerFetcher>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val settings = mockk<Settings>()

    private val resolver = BrandPageBannerResolver(
        layoutVacationBannerFetcher = layoutVacationBannerFetcher,
        brandPageProximityInsightBannerFetcher = brandPageProximityInsightBannerFetcher,
        sessionDataProvider = sessionDataProvider,
        settings = settings,
    )

    @BeforeEach
    fun setUp() {
        every { sessionDataProvider.get() } returns sessionData
        givenVacationBannerEnabled(true)
    }

    @Test
    fun `shows the vacation banner on the brand page without asking for a proximity insight`() {
        every { layoutVacationBannerFetcher.getBannerOrNull(brandToken) } returns VACATION_BANNER

        assertThat(resolver.getBanner(brandToken = brandToken, surface = Surface.BRAND_PAGE))
            .isEqualTo(VACATION_BANNER)
        assertThatMetric(BrandPageBannerRequestMetric)
            .withLabels(Labels.SURFACE withValue Surface.BRAND_PAGE, Labels.HAS_BANNER withValue true)
            .hasCountOf(1)
    }

    @Test
    fun `shows the vacation banner on the product page`() {
        every { layoutVacationBannerFetcher.getBannerOrNull(brandToken) } returns VACATION_BANNER

        assertThat(resolver.getBanner(brandToken = brandToken, surface = Surface.PDP)).isEqualTo(VACATION_BANNER)
        assertThatMetric(BrandPageBannerRequestMetric)
            .withLabels(Labels.SURFACE withValue Surface.PDP, Labels.HAS_BANNER withValue true)
            .hasCountOf(1)
    }

    @Test
    fun `returns the proximity insight banner on the brand page when the brand is not on vacation`() {
        every { layoutVacationBannerFetcher.getBannerOrNull(brandToken) } returns null
        every { brandPageProximityInsightBannerFetcher.getBanner(brandToken) } returns PROXIMITY_BANNER

        assertThat(resolver.getBanner(brandToken = brandToken, surface = Surface.BRAND_PAGE))
            .isEqualTo(PROXIMITY_BANNER)
        assertThatMetric(BrandPageBannerRequestMetric)
            .withLabels(Labels.SURFACE withValue Surface.BRAND_PAGE, Labels.HAS_BANNER withValue true)
            .hasCountOf(1)
    }

    @Test
    fun `returns no banner on the product page without asking for a proximity insight`() {
        every { layoutVacationBannerFetcher.getBannerOrNull(brandToken) } returns null

        assertThat(resolver.getBanner(brandToken = brandToken, surface = Surface.PDP))
            .isEqualTo(BrandViewBannerResponse())
        assertThatMetric(BrandPageBannerRequestMetric)
            .withLabels(Labels.SURFACE withValue Surface.PDP, Labels.HAS_BANNER withValue false)
            .hasCountOf(1)
    }

    @Test
    fun `skips the vacation banner and falls through to the proximity insight when the setting is off`() {
        givenVacationBannerEnabled(false)
        every { brandPageProximityInsightBannerFetcher.getBanner(brandToken) } returns PROXIMITY_BANNER

        assertThat(resolver.getBanner(brandToken = brandToken, surface = Surface.BRAND_PAGE))
            .isEqualTo(PROXIMITY_BANNER)
    }

    @Test
    fun `returns no banner on the product page when the setting is off`() {
        givenVacationBannerEnabled(false)

        assertThat(resolver.getBanner(brandToken = brandToken, surface = Surface.PDP))
            .isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `skips the vacation banner for a viewer with no session`() {
        every { sessionDataProvider.get() } returns null

        assertThat(resolver.getBanner(brandToken = brandToken, surface = Surface.PDP))
            .isEqualTo(BrandViewBannerResponse())
    }

    private fun givenVacationBannerEnabled(enabled: Boolean) {
        every { settings.get(sessionData, ENABLE_LAYOUT_VACATION_BANNER_261214) } returns enabled
    }
}
