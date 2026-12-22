package com.faire.catalogs.pricing_parity.banners
import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.SHOW
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerShowJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEgregiousPricingAlertBannerShowJobHandlerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: MsrpEgregiousPricingAlertBannerShowJobHandler

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `publishes a SHOW event for each brand in the job`() {
        val firstBrandToken = Token.generate<BRAND>()
        val secondBrandToken = Token.generate<BRAND>()
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = firstBrandToken,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime(),
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = secondBrandToken,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime(),
        )
        eventBus.clearAllEvents()

        handler.handle(
            MsrpEgregiousPricingAlertBannerShowJob(brandTokens = listOf(firstBrandToken, secondBrandToken)),
        )

        val events = eventBus.takeEvents<BrandAlertBannerEvent>()
        assertThat(events).hasSize(2)
        assertThat(events.mapToSet { it.operation }).containsExactly(SHOW)
        assertThat(events.map { it.brandToken }).containsExactlyInAnyOrder(firstBrandToken, secondBrandToken)
    }
}
