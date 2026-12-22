package com.faire.layout.category_page.global_layout_recommenders

import com.faire.common.DateTimes
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Retailer.InsiderMembershipState
import faire.promotional_events.PromotionalEventPhase
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.MethodSource

private val START_TIME = DateTime(2027, 1, 19, 0, 0, DateTimes.EASTERN_TIMEZONE)
private val END_TIME = DateTime(2027, 1, 21, 23, 59, 59, DateTimes.EASTERN_TIMEZONE)

private val PRE_MARKET_PHASES = listOf(
    PromotionalEventPhase.MARKET_LIST,
    PromotionalEventPhase.RETAILER_PRE_SHOW,
    PromotionalEventPhase.PRE_COMPUTE_HOMEPAGE,
)
private val NO_BANNER_PHASES = listOf(
    PromotionalEventPhase.BRAND_PORTAL,
    PromotionalEventPhase.INACTIVE,
    PromotionalEventPhase.PROMOTIONAL_EVENT_PHASE_UNSPECIFIED,
    null,
)
private val INSIDER_TAGLINE_STATES = setOf(InsiderMembershipState.ACTIVE, InsiderMembershipState.ELIGIBLE)

@TagProductArea(ProductArea.MARKETS)
internal class MarketAnnouncementBannerVariantResolverTest {
    @ParameterizedTest
    @MethodSource("preMarketPhasesWithInsiderTaglineStates")
    fun `pre-market phases show the Insider tagline to active and eligible retailers`(
        phase: PromotionalEventPhase,
        insiderMembershipState: InsiderMembershipState,
    ) {
        assertThat(resolve(phase = phase, insiderMembershipState = insiderMembershipState))
            .isEqualTo(MarketAnnouncementBannerVariant.PreMarket(showInsiderTagline = true))
    }

    @ParameterizedTest
    @MethodSource("preMarketPhasesWithPlainTaglineStates")
    fun `pre-market phases show the plain tagline to every other retailer`(
        phase: PromotionalEventPhase,
        insiderMembershipState: InsiderMembershipState,
    ) {
        assertThat(resolve(phase = phase, insiderMembershipState = insiderMembershipState))
            .isEqualTo(MarketAnnouncementBannerVariant.PreMarket(showInsiderTagline = false))
    }

    @Test
    fun `Insider Day shows the Insider Day banner to active Insiders`() {
        assertThat(
            resolve(phase = PromotionalEventPhase.INSIDER_DAY, insiderMembershipState = InsiderMembershipState.ACTIVE),
        ).isEqualTo(MarketAnnouncementBannerVariant.InsiderDay)
    }

    @Test
    fun `Insider Day shows the pre-market Insider tagline to eligible retailers`() {
        assertThat(
            resolve(phase = PromotionalEventPhase.INSIDER_DAY, insiderMembershipState = InsiderMembershipState.ELIGIBLE),
        ).isEqualTo(MarketAnnouncementBannerVariant.PreMarket(showInsiderTagline = true))
    }

    @ParameterizedTest
    @EnumSource(value = InsiderMembershipState::class, names = ["ACTIVE", "ELIGIBLE"], mode = EnumSource.Mode.EXCLUDE)
    fun `Insider Day shows the plain pre-market tagline to every other retailer`(
        insiderMembershipState: InsiderMembershipState,
    ) {
        assertThat(resolve(phase = PromotionalEventPhase.INSIDER_DAY, insiderMembershipState = insiderMembershipState))
            .isEqualTo(MarketAnnouncementBannerVariant.PreMarket(showInsiderTagline = false))
    }

    @ParameterizedTest
    @EnumSource(InsiderMembershipState::class)
    fun `showtime shows Day 1 on the first day of the market`(insiderMembershipState: InsiderMembershipState) {
        assertThat(
            resolve(
                phase = PromotionalEventPhase.STANDARD_SHOWTIME,
                insiderMembershipState = insiderMembershipState,
                now = START_TIME.plusHours(10),
            ),
        ).isEqualTo(MarketAnnouncementBannerVariant.ShowtimeDay(dayNumber = 1))
    }

    @Test
    fun `showtime keeps the day number while a full day remains`() {
        assertThat(
            resolve(
                phase = PromotionalEventPhase.STANDARD_SHOWTIME,
                insiderMembershipState = InsiderMembershipState.ACTIVE,
                now = END_TIME.minusDays(1),
            ),
        ).isEqualTo(MarketAnnouncementBannerVariant.ShowtimeDay(dayNumber = 2))
    }

    @Test
    fun `showtime switches to the final day once less than a full day remains`() {
        assertThat(
            resolve(
                phase = PromotionalEventPhase.STANDARD_SHOWTIME,
                insiderMembershipState = InsiderMembershipState.ACTIVE,
                now = END_TIME.minusDays(1).plusSeconds(1),
            ),
        ).isEqualTo(MarketAnnouncementBannerVariant.FinalDay)
    }

    @ParameterizedTest
    @MethodSource("noBannerPhasesWithInsiderStates")
    fun `shows no banner outside the market stages`(
        phase: PromotionalEventPhase?,
        insiderMembershipState: InsiderMembershipState,
    ) {
        assertThat(resolve(phase = phase, insiderMembershipState = insiderMembershipState)).isNull()
    }

    private fun resolve(
        phase: PromotionalEventPhase?,
        insiderMembershipState: InsiderMembershipState,
        now: DateTime = START_TIME.minusDays(3),
    ): MarketAnnouncementBannerVariant? = MarketAnnouncementBannerVariantResolver.resolve(
        phase = phase,
        insiderMembershipState = insiderMembershipState,
        startTime = START_TIME,
        endTime = END_TIME,
        now = now,
    )

    companion object {
        @JvmStatic
        fun preMarketPhasesWithInsiderTaglineStates(): List<Arguments> = phasesWithInsiderStates(
            phases = PRE_MARKET_PHASES,
            insiderMembershipStates = INSIDER_TAGLINE_STATES,
        )

        @JvmStatic
        fun preMarketPhasesWithPlainTaglineStates(): List<Arguments> = phasesWithInsiderStates(
            phases = PRE_MARKET_PHASES,
            insiderMembershipStates = InsiderMembershipState.entries - INSIDER_TAGLINE_STATES,
        )

        @JvmStatic
        fun noBannerPhasesWithInsiderStates(): List<Arguments> = phasesWithInsiderStates(
            phases = NO_BANNER_PHASES,
            insiderMembershipStates = InsiderMembershipState.entries,
        )

        private fun phasesWithInsiderStates(
            phases: List<PromotionalEventPhase?>,
            insiderMembershipStates: Collection<InsiderMembershipState>,
        ): List<Arguments> = phases.flatMap { phase ->
            insiderMembershipStates.map { insiderMembershipState -> Arguments.of(phase, insiderMembershipState) }
        }
    }
}
