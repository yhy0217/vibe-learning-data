package com.faire.carts.producers

import com.faire.carts.CartRetailerFixture
import com.faire.carts.v2.InsiderNuxToastMessageGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.money.MoneyChanger
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.InformationMessage
import com.faire.retailers.insider.CoreInsiderNuxService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.insider.InsiderExperienceState
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class InsiderNuxToastMessageProducerTest {
    private val settings = mockk<Settings>()
    private val coreInsiderNuxService = mockk<CoreInsiderNuxService>()
    private val generator = mockk<InsiderNuxToastMessageGenerator>()
    private val moneyChanger = mockk<MoneyChanger>()
    private val producer = InsiderNuxToastMessageProducer(settings, coreInsiderNuxService, generator, moneyChanger)

    private val retailer = CartRetailerFixture.create()
    private val sessionData = mockk<SessionData>(relaxed = true) {
        every { retailerToken } returns retailer.token
    }
    private val brand = "b1".toToken<BRAND>()
    private val benefits = mapOf(brand to ApplicableMembershipBenefits())

    @Test
    fun `returns empty when not in treatment`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns false

        assertThat(producer.produces(sessionData, retailer, listOf(), benefits, USD)).isEmpty()
    }

    @Test
    fun `returns empty when unenrolled`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns true
        every { coreInsiderNuxService.getInsiderExperienceState(any(), any()) } returns InsiderExperienceState.UNENROLLED

        assertThat(producer.produces(sessionData, retailer, listOf(), benefits, USD)).isEmpty()
    }

    @Test
    fun `delegates to generator when trial`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns true
        every { coreInsiderNuxService.getInsiderExperienceState(any(), any()) } returns InsiderExperienceState.TRIAL
        every { coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(any()) } returns true
        val expected: Map<Token<BRAND>, InformationMessage> = mapOf(brand to InformationMessage(title = "x"))
        every { generator.buildNuxToastMessages(any(), any(), any(), any(), any()) } returns expected

        assertThat(producer.produces(sessionData, retailer, listOf(), benefits, USD)).isEqualTo(expected)
    }

    @Test
    fun `returns empty when the trial started before the NUX launch`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns true
        every { coreInsiderNuxService.getInsiderExperienceState(any(), any()) } returns InsiderExperienceState.TRIAL
        every { coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(any()) } returns false

        assertThat(producer.produces(sessionData, retailer, listOf(), benefits, USD)).isEmpty()
    }
}
