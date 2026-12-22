package com.faire.brand.exclusivity

import com.faire.brand.BrandViewExclusivityData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.UrlFactory
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PromoDisplayText.PromoType
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageExclusivityCardBuilderTest {
    private val brandToken = Token.generate<BRAND>()
    private val agreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()

    private val exclusivityActionDisplayInfoStringGenerator = mockk<ExclusivityActionDisplayInfoStringGenerator> {
        every { getActiveExclusivityPromoCardTitle(any()) } returns "Active title"
        every { getActiveExclusivityPromoCardNote(any()) } returns "Active note"
        every { getExclusivityRequestedPromoCardTitle(any()) } returns "Requested title"
        every { getExclusivityRequestedPromoCardNote(any()) } returns "Requested note"
        every { getUnsettledExclusivityPromoCardTitle(any()) } returns "Unsettled title"
    }

    private val builder = BrandPageExclusivityCardBuilder(
        stringTranslator = FakeEnglishStringTranslator(),
        urlFactoryBuilderProvider = urlFactoryBuilderProvider(),
        exclusivityActionDisplayInfoStringGenerator = exclusivityActionDisplayInfoStringGenerator,
    )

    @Test
    fun `offers an agreement in a card that opens no details when one is available`() {
        val data = build(info(State.AVAILABLE))!!

        with(data.promoCard!!) {
            assertThat(title).isEqualTo("Exclusivity is available in your area")
            assertThat(type).isEqualTo(PromoType.EXCLUSIVITY)
        }
        assertThat(data.brandInfoCtaText).isNull()
        assertThat(data.brandInfoCtaLink).isNull()
    }

    @Test
    fun `builds an active card on the web that opens the exclusivity modal on the brand page`() {
        val data = build(activeInfo(State.ACTIVE), isMobile = false)!!

        with(data.promoCard!!) {
            assertThat(title).isEqualTo("Active title")
            assertThat(note).isEqualTo("Active note")
            assertThat(type).isEqualTo(PromoType.EXCLUSIVITY)
        }
        assertThat(data.brandInfoCtaText).isEqualTo("Exclusivity details")
        assertThat(data.brandInfoCtaLink).isEqualTo(modalPage(agreementToken))
    }

    @Test
    fun `builds an active card on mobile that opens the exclusivity landing page`() {
        val data = build(activeInfo(State.ACTIVE), isMobile = true)!!

        assertThat(data.brandInfoCtaLink).isEqualTo(LANDING_PAGE)
    }

    @Test
    fun `builds a pending agreement as an active card, which the header tag does not`() {
        val data = build(activeInfo(State.PENDING), isMobile = false)!!

        assertThat(data.promoCard!!.title).isEqualTo("Active title")
        assertThat(data.brandInfoCtaLink).isEqualTo(modalPage(agreementToken))
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `builds a requested card that opens the exclusivity landing page whatever the platform`(isMobile: Boolean) {
        val data = build(requestedInfo(), isMobile = isMobile)!!

        with(data.promoCard!!) {
            assertThat(title).isEqualTo("Requested title")
            assertThat(note).isEqualTo("Requested note")
            assertThat(type).isEqualTo(PromoType.EXCLUSIVITY)
        }
        assertThat(data.brandInfoCtaText).isEqualTo("Exclusivity details")
        assertThat(data.brandInfoCtaLink).isEqualTo(LANDING_PAGE)
    }

    @Test
    fun `builds an unsettled card on the web that opens the exclusivity modal on the brand page`() {
        val data = build(unsettledInfo(), isMobile = false)!!

        assertThat(data.promoCard!!.title).isEqualTo("Unsettled title")
        assertThat(data.brandInfoCtaText).isEqualTo("Exclusivity details")
        assertThat(data.brandInfoCtaLink).isEqualTo(modalPage(agreementToken))
    }

    @Test
    fun `builds an unsettled card on mobile that opens the exclusivity landing page`() {
        val data = build(unsettledInfo(), isMobile = true)!!

        assertThat(data.brandInfoCtaLink).isEqualTo(LANDING_PAGE)
    }

    @ParameterizedTest
    @MethodSource("statesWithoutAnOffer")
    fun `builds nothing for the states that offer the viewer nothing`(state: State?) {
        assertThat(build(info(state))).isNull()
    }

    @Test
    fun `fails when an active agreement has no commitment balance`() {
        assertThrows<NullPointerException> { build(activeInfo(State.ACTIVE).copy(commitmentRemaining = null)) }
    }

    @Test
    fun `fails when an active agreement has no token`() {
        assertThrows<NullPointerException> { build(activeInfo(State.ACTIVE).copy(agreementToken = null)) }
    }

    @Test
    fun `fails when an unsettled agreement has no commitment balance`() {
        assertThrows<NullPointerException> { build(unsettledInfo().copy(commitmentRemaining = null)) }
    }

    @Test
    fun `fails when a requested agreement has no request state`() {
        assertThrows<NullPointerException> { build(requestedInfo().copy(agreementRequestState = null)) }
    }

    @Test
    fun `fails when a requested agreement has no proposal`() {
        assertThrows<NullPointerException> { build(requestedInfo().copy(retailerMinimumSpendProposal = null)) }
    }

    private fun build(info: BrandPageExclusivityInfo, isMobile: Boolean = false): BrandViewExclusivityData? =
        builder.build(info = info, brandToken = brandToken, isMobile = isMobile)

    private fun info(state: State?): BrandPageExclusivityInfo = BrandPageExclusivityInfo(
        state = state,
        agreementToken = null,
        agreementEndAt = null,
        agreementRequestState = null,
        retailerMinimumSpendProposal = null,
        brandMinimumSpendCounterOffer = null,
        commitmentRemaining = null,
    )

    private fun activeInfo(state: State): BrandPageExclusivityInfo = info(state).copy(
        agreementToken = agreementToken,
        agreementEndAt = DateTime(2030, 1, 1, 0, 0),
        commitmentRemaining = FaireMoney(amountCents = 100_00L, currency = "USD"),
    )

    private fun unsettledInfo(): BrandPageExclusivityInfo = info(State.UNSETTLED_AGREEMENT).copy(
        agreementToken = agreementToken,
        commitmentRemaining = FaireMoney(amountCents = 25_00L, currency = "USD"),
    )

    private fun requestedInfo(): BrandPageExclusivityInfo = info(State.REQUESTED).copy(
        agreementRequestState = ExclusivityAgreementRequest.State.WAITING_ON_BRAND,
        retailerMinimumSpendProposal = FaireMoney(amountCents = 500_00L, currency = "USD"),
    )

    private fun modalPage(agreementToken: Token<EXCLUSIVITY_AGREEMENT>): String =
        "https://faire.test/brand/modal/${agreementToken.id}"

    private fun urlFactoryBuilderProvider(): UrlFactory.Builder.Provider {
        val urlFactory = mockk<UrlFactory> {
            every { exclusivityLandingPage(brandToken) } returns LANDING_PAGE.toHttpUrl()
            every { brandPageWithExclusivityModal(brandToken, any()) } answers {
                modalPage(secondArg<Token<EXCLUSIVITY_AGREEMENT>>()).toHttpUrl()
            }
        }
        val builder = mockk<UrlFactory.Builder> {
            every { build(any(), any()) } returns urlFactory
        }
        return mockk {
            every { get() } returns builder
        }
    }

    companion object {
        @JvmStatic
        fun statesWithoutAnOffer(): List<State?> = listOf(
            State.BLOCKED,
            State.NOT_AVAILABLE,
            State.ZIPCODE_BLOCKED,
            State.NOT_ENABLED,
            State.STATE_UNKNOWN,
            null,
        )
    }
}

private const val LANDING_PAGE = "https://faire.test/exclusivity"
