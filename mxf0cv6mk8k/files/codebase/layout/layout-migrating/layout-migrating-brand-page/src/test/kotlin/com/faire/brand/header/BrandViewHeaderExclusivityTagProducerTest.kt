package com.faire.brand.header

import com.faire.brand.exclusivity.BrandPageExclusivityInfo
import com.faire.brand.exclusivity.ExclusivityActionDisplayInfoStringGenerator
import com.faire.brand.exclusivity.ExclusivityState
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.common.Token
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.proto.data.FaireMoney
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.proximity_insight.ProximityInsightBannerVisibilityResolver
import com.faire.proximity_insight.ProximityInsightDecision
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.MethodSource

private val FIRING_DECISION =
    ProximityInsightDecision.NOT_EVALUATED.copy(shouldFire = true, evaluated = true)

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewHeaderExclusivityTagProducerTest {
    private val agreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()
    private val agreementEndAt = DateTime(2017, 6, 15, 0, 0, 0, 0, DateTimeZone.UTC)
    private val sessionData = mockk<SessionData>()

    private val exclusivityActionDisplayInfoStringGenerator = mockk<ExclusivityActionDisplayInfoStringGenerator>()
    private val proximityInsightBannerVisibilityResolver = mockk<ProximityInsightBannerVisibilityResolver>()

    private val producer = BrandViewHeaderExclusivityTagProducer(
        stringTranslator = FakeEnglishStringTranslator(),
        exclusivityActionDisplayInfoStringGenerator = exclusivityActionDisplayInfoStringGenerator,
        proximityInsightBannerVisibilityResolver = proximityInsightBannerVisibilityResolver,
    )

    @Test
    fun `returns null when the viewer has no exclusivity info`() {
        assertThat(produce(null)).isNull()
    }

    @ParameterizedTest
    @MethodSource("statesWithoutAnOffer")
    fun `returns null for the states that offer the viewer nothing`(state: State?) {
        assertThat(produce(info(state))).isNull()
    }

    @Test
    fun `returns available HeaderTag when state is available`() {
        givenBannerWillMakeTheOffer(false)

        with(produce(info(State.AVAILABLE))!!) {
            assertThat(label).isEqualTo("Exclusivity available")
            assertThat(ctaText).isNull()
            assertThat(icon).isNull()
            assertThat(ctaNavigationAction!!.deferredToClientAction!!.exclusivityMetaData!!.agreementToken).isNull()
        }
    }

    @Test
    fun `withholds the available HeaderTag when the proximity insight modal will make the same offer`() {
        givenBannerWillMakeTheOffer(true)

        assertThat(produce(info(State.AVAILABLE))).isNull()
    }

    @Test
    fun `returns pending HeaderTag when state is pending`() {
        with(produce(info(State.PENDING))!!) {
            assertThat(label).isEqualTo("Exclusivity: Pending")
            assertThat(ctaText).isNull()
            assertThat(ctaNavigationAction!!.deferredToClientAction!!.exclusivityMetaData!!.agreementToken).isNull()
            assertThat(icon).isNull()
        }
    }

    @Test
    fun `returns pending HeaderTag when state is requested`() {
        with(produce(info(State.REQUESTED))!!) {
            assertThat(label).isEqualTo("Exclusivity: Pending")
            assertThat(ctaText).isNull()
            assertThat(ctaNavigationAction!!.deferredToClientAction!!.exclusivityMetaData!!.agreementToken).isNull()
            assertThat(icon).isNull()
        }
    }

    /**
     * Outside [State.AVAILABLE] the arm cannot change what this produces, so consulting it would record an
     * experiment exposure for a viewer who sees the same header in either arm.
     */
    @ParameterizedTest
    @EnumSource(names = ["PENDING", "REQUESTED", "ACTIVE", "UNSETTLED_AGREEMENT"])
    fun `does not consult the proximity insight arm for a state that keeps its tag regardless`(state: State) {
        every { proximityInsightBannerVisibilityResolver.shouldShowBanner(any(), any()) } throws
            AssertionError("the arm was consulted for a viewer whose tag was never at stake")
        every { exclusivityActionDisplayInfoStringGenerator.getActiveExclusivityPromoCardTitle(any()) } returns "Active"
        every { exclusivityActionDisplayInfoStringGenerator.getUnsettledExclusivityPromoCardTitle(any()) } returns "Owed"

        assertThat(produce(activeInfo(state))).isNotNull()
    }

    @Test
    fun `returns active HeaderTag labelled by the exclusivity title generator`() {
        every {
            exclusivityActionDisplayInfoStringGenerator.getActiveExclusivityPromoCardTitle(
                ExclusivityState.Active(
                    commitmentBalanceLeftToSpend = COMMITMENT_REMAINING,
                    exclusivityAgreementToken = agreementToken,
                    exclusivityAgreementEndAt = agreementEndAt,
                ),
            )
        } returns "Exclusivity: \$100 left to spend by $agreementEndAt"

        with(produce(activeInfo(State.ACTIVE))!!) {
            assertThat(label).isEqualTo("Exclusivity: \$100 left to spend by $agreementEndAt")
            assertThat(ctaText).isNull()
            assertThat(ctaNavigationAction!!.deferredToClientAction!!.exclusivityMetaData!!.agreementToken)
                .isEqualTo(agreementToken.id)
            assertThat(icon).isNull()
        }
    }

    @Test
    fun `returns unsettled HeaderTag labelled by the exclusivity title generator`() {
        every {
            exclusivityActionDisplayInfoStringGenerator.getUnsettledExclusivityPromoCardTitle(
                ExclusivityState.Unsettled(
                    commitmentBalanceLeftToSpend = COMMITMENT_REMAINING,
                    exclusivityAgreementToken = agreementToken,
                ),
            )
        } returns "Exclusivity: \$25.00 owed on agreement"

        with(produce(activeInfo(State.UNSETTLED_AGREEMENT))!!) {
            assertThat(label).isEqualTo("Exclusivity: \$25.00 owed on agreement")
            assertThat(ctaText).isNull()
            assertThat(ctaNavigationAction!!.deferredToClientAction!!.exclusivityMetaData!!.agreementToken)
                .isEqualTo(agreementToken.id)
            assertThat(icon).isNull()
        }
    }

    @Test
    fun `fails when an active agreement has no commitment balance`() {
        assertThrows<NullPointerException> { produce(activeInfo(State.ACTIVE).copy(commitmentRemaining = null)) }
    }

    @Test
    fun `fails when an unsettled agreement has no token`() {
        assertThrows<NullPointerException> {
            produce(activeInfo(State.UNSETTLED_AGREEMENT).copy(agreementToken = null))
        }
    }

    private fun givenBannerWillMakeTheOffer(willMakeTheOffer: Boolean) {
        every {
            proximityInsightBannerVisibilityResolver.shouldShowBanner(FIRING_DECISION, sessionData)
        } returns willMakeTheOffer
    }

    private fun produce(exclusivityInfo: BrandPageExclusivityInfo?): HeaderTag? {
        return producer.produce(
            exclusivityInfo = exclusivityInfo,
            proximityInsightDecision = FIRING_DECISION,
            sessionData = sessionData,
        )
    }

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
        agreementEndAt = agreementEndAt,
        commitmentRemaining = COMMITMENT_REMAINING,
    )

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

private val COMMITMENT_REMAINING = FaireMoney(amountCents = 25_00L, currency = "USD")
