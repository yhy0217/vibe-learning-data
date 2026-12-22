package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.TestClock
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BuyModePdpTreatmentProducerTest {
    private val retailer = Token.generate<RETAILER>()
    private val retailerSession = FakeRetailerSessionData(retailer)
    private val brand = Token.generate<BRAND>()
    private val clock = TestClock()
    private val settings = mockk<Settings>()
    private val journey = mockk<BuyModeJourneyResolver>()
    private val resolver = BuyModePdpTreatmentProducer(
        settings = settings,
        clock = clock,
        journeyResolver = journey,
        journeyLogger = BuyModePdpJourneyLogger(),
    )

    @Test
    fun `journey metric exposes the bucket label key`() {
        assertThat(BuyModeJourneyResolvedMetric.Labels.BUCKET.name).isEqualTo("bucket")
    }

    @Test
    fun `logged out is ineligible without setting or journey access`() {
        assertThat(resolver.produces(context(session = FakeLoggedOutSessionData))).isEqualTo(BuyModePdpTreatment.Ineligible)
    }

    @Test
    fun `account just under thirty days is ineligible regardless of order status`() {
        assertThat(resolver.produces(context(createdAt = clock.currentDateTime().minusDays(30).plusMillis(1).millis)))
            .isEqualTo(BuyModePdpTreatment.Ineligible)
    }

    @Test
    fun `non-retailer is ineligible without setting or journey access`() {
        assertThat(resolver.produces(context(session = FakeBrandSessionData(brand))))
            .isEqualTo(BuyModePdpTreatment.Ineligible)
    }

    @Test
    fun `treatment resolves a returning journey`() {
        every { settings.get(retailerSession, PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106) } returns true
        val returning = BuyModeJourney.Returning(clock.currentDateTime().minusDays(1))
        every { journey.resolve(retailer, brand) } returns returning

        assertThat(resolver.produces(context())).isEqualTo(BuyModePdpTreatment.Treatment(returning))
    }

    @Test
    fun `missing account age is ineligible`() {
        assertThat(resolver.produces(context(createdAt = null))).isEqualTo(BuyModePdpTreatment.Ineligible)
    }

    @Test
    fun `decision does not look up the page template`() {
        every { settings.get(retailerSession, PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106) } returns false
        every { journey.resolve(retailer, brand) } returns BuyModeJourney.NewToBrand
        val compiler = mockk<LayoutCompiler<*>>(relaxed = true)

        assertThat(resolver.produces(context().setLayoutCompiler(compiler)))
            .isEqualTo(BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand))
        verify(exactly = 0) { compiler.getPageTemplate(any()) }
    }

    @Test
    fun `control resolves journey at the thirty day boundary`() {
        every { settings.get(retailerSession, PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106) } returns false
        every { journey.resolve(retailer, brand) } returns BuyModeJourney.NewToBrand

        assertThat(resolver.produces(context())).isEqualTo(BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand))
    }

    @Test
    fun `treatment preserves unknown for control fallback`() {
        every { settings.get(retailerSession, PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106) } returns true
        val unknown = BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED)
        every { journey.resolve(retailer, brand) } returns unknown
        val context = context()

        assertThat(resolver.produces(context)).isEqualTo(BuyModePdpTreatment.Treatment(unknown))
    }

    private fun context(
        session: SessionData = retailerSession,
        createdAt: Long? = clock.currentDateTime().minusDays(30).millis,
    ): LayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailer: LayoutRetailer = LayoutRetailer(token = this@BuyModePdpTreatmentProducerTest.retailer.id, createdAtMillis = createdAt)
        }.setLayoutBrand(LayoutBrand(token = brand.id))
    }
}
