package com.faire.carts.producers

import com.faire.carts.CartRetailerFixture
import com.faire.carts.CartSetting
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.core.env.FakeEnvModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClockModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.proto.carts.CartRetailerCoachBanner
import com.faire.retailers.client.FakeRetailersServiceClient
import com.faire.retailers.client.FakeRetailersServiceClientModule
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.OPENING_SOON)
internal class RetailerCoachCartBannerProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(TestClockModule())
            install(NoOpMetricsModule)
            install(FaireExecutorsModule())
            install(DefaultSettingsModule())
            install(StringTranslatorModule)
            install(ActionScopedLocaleKeyModule())
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(FakeRetailersServiceClientModule)
        }
    }

    @Inject
    private lateinit var producer: RetailerCoachCartBannerProducer

    @Inject
    private lateinit var retailersServiceClient: FakeRetailersServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private val retailer = CartRetailerFixture.create()

    private val firstPageRequest = requestWith(
        PaginatedFilteredBrandCartRetrievalParams(
            maxResults = 20,
            cursor = null,
            query = null,
            filterBrandCartsByKeys = setOf(),
            savedForLater = null,
            hasFbfBenefits = null,
        ),
    )

    @Test
    fun `returns banner on web first page when retailer is eligible`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailer.token, true)

        val banner = actionScopedRequestInformationProvider.asWebBrowser(enterActionScope = true) {
            producer.produce(retailer, firstPageRequest)
        }

        assertThat(banner).isEqualTo(
            CartRetailerCoachBanner(
                title = "Talk to a retail expert about what to stock for opening day",
                subtitle = "They’ll review your cart and recommend products that fit your store.",
                ctaText = "Book a call",
                modalParam = "retailer_coach_booking_modal",
            ),
        )
    }

    @Test
    fun `returns null when carts kill switch is disabled`() {
        settingsMutator.writeSingleValue(CartSetting.ENABLE_RETAILER_COACH_CART_BANNER_261211, false)
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailer.token, true)

        val banner = actionScopedRequestInformationProvider.asWebBrowser(enterActionScope = true) {
            producer.produce(retailer, firstPageRequest)
        }

        assertThat(banner).isNull()
    }

    @Test
    fun `returns null when retailer is not eligible`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailer.token, false)

        val banner = actionScopedRequestInformationProvider.asWebBrowser(enterActionScope = true) {
            producer.produce(retailer, firstPageRequest)
        }

        assertThat(banner).isNull()
    }

    @Test
    fun `returns null on mobile app`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailer.token, true)

        val banner = actionScopedRequestInformationProvider.asMobileClient(enterActionScope = true) {
            producer.produce(retailer, firstPageRequest)
        }

        assertThat(banner).isNull()
    }

    @Test
    fun `returns null on perf dark reads`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailer.token, true)

        val banner = actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(RequestInformation.PERF_DARK_READ_HEADER to "DEFAULT"),
            enterActionScope = true,
        ) {
            producer.produce(retailer, firstPageRequest)
        }

        assertThat(banner).isNull()
    }

    @Test
    fun `returns null on paginated follow-up page`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailer.token, true)
        val followUpRequest = requestWith(
            PaginatedFilteredBrandCartRetrievalParams(
                maxResults = 20,
                cursor = "next-cursor",
                query = null,
                filterBrandCartsByKeys = setOf(),
                savedForLater = null,
                hasFbfBenefits = null,
            ),
        )

        val banner = actionScopedRequestInformationProvider.asWebBrowser(enterActionScope = true) {
            producer.produce(retailer, followUpRequest)
        }

        assertThat(banner).isNull()
    }

    @Test
    fun `fails closed and returns null when eligibility rpc throws`() {
        retailersServiceClient.failRetailerCoachEligibilityLookups(RuntimeException("RPC timeout"))

        val banner = actionScopedRequestInformationProvider.asWebBrowser(enterActionScope = true) {
            producer.produce(retailer, firstPageRequest)
        }

        assertThat(banner).isNull()
    }

    private fun requestWith(params: BrandCartRetrievalParams): ValidatedGetCartRequest = mockk {
        every { retrievalParams } returns params
    }
}
