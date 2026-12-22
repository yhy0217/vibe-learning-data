package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.direct.FaireDirectFirstOrderIncentive
import com.faire.direct.FaireDirectFirstOrderIncentiveService
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class FaireDirectFirstOrderIncentiveProducerTest {
    private val service = mockk<FaireDirectFirstOrderIncentiveService>()
    private val stringTranslator = mockk<StringTranslator>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val settings = mockk<Settings>()

    private val producer = FaireDirectFirstOrderIncentiveProducer(
        faireDirectFirstOrderIncentiveService = service,
        stringTranslator = stringTranslator,
        moneyFormatter = moneyFormatter,
        settings = settings,
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = mockk<SessionData>(relaxed = true)
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)

    @BeforeEach
    fun setUp() {
        mockkObject(RetailerSessionData)
        every { RetailerSessionData.fromSessionData(sessionData) } returns retailerSessionData
        every { retailerSessionData.retailerToken } returns retailerToken
        gateEnabled(true)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(RetailerSessionData)
    }

    @Test
    fun `produces the capped copy when the incentive carries a maximum`() {
        stubIncentive(FaireDirectFirstOrderIncentive(amountBps = 1_500L, maxPercentageDiscountAmount = moneyOf(100_00L, USD)))
        every { moneyFormatter.format(moneyOf(100_00L, USD), showCents = MoneyFormatter.ShowCents.NEVER) } returns "$100"
        every {
            stringTranslator.get("pdp.header_tag.faire_direct_incentive", "15", "$100")
        } returns "15% off (up to $100)"

        assertThat(producer.produce(brandToken, sessionData)).isEqualTo("15% off (up to $100)")
    }

    @Test
    fun `produces the uncapped copy when the incentive has no maximum`() {
        stubIncentive(FaireDirectFirstOrderIncentive(amountBps = 2_000L, maxPercentageDiscountAmount = null))
        every {
            stringTranslator.get("pdp.header_tag.faire_direct_incentive_no_cap", "20")
        } returns "20% off"

        assertThat(producer.produce(brandToken, sessionData)).isEqualTo("20% off")
    }

    @Test
    fun `produces null when the retailer has no incentive for this brand`() {
        stubIncentive(null)

        assertThat(producer.produce(brandToken, sessionData)).isNull()
    }

    /**
     * The gate is checked before the discount read so control traffic does not pay for a result it discards, which
     * is why this also asserts the service is never consulted.
     */
    @Test
    fun `produces null without reading discounts when the redesign gate is off`() {
        gateEnabled(false)

        assertThat(producer.produce(brandToken, sessionData)).isNull()
    }

    @Test
    fun `produces null for a session with no retailer`() {
        every { RetailerSessionData.fromSessionData(sessionData) } returns null

        assertThat(producer.produce(brandToken, sessionData)).isNull()
    }

    private fun stubIncentive(incentive: FaireDirectFirstOrderIncentive?) {
        every { service.getFirstOrderIncentive(retailerToken, brandToken) } returns incentive
    }

    private fun gateEnabled(enabled: Boolean) {
        every { settings.get(retailerSessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns enabled
    }
}
