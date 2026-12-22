package com.faire.catalogs.pricing_parity.banners
import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.HIDE
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerHideJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEgregiousPricingAlertBannerHideJobHandlerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: MsrpEgregiousPricingAlertBannerHideJobHandler

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `publishes a HIDE event for each brand in the job`() {
        val firstBrandToken = Token.generate<BRAND>()
        val secondBrandToken = Token.generate<BRAND>()
        eventBus.clearAllEvents()

        handler.handle(
            MsrpEgregiousPricingAlertBannerHideJob(brandTokens = listOf(firstBrandToken, secondBrandToken)),
        )

        val events = eventBus.takeEvents<BrandAlertBannerEvent>()
        assertThat(events).hasSize(2)
        assertThat(events.mapToSet { it.operation }).containsExactly(HIDE)
        assertThat(events.map { it.brandToken }).containsExactlyInAnyOrder(firstBrandToken, secondBrandToken)
    }
}
