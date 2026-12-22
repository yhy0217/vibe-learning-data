package com.faire.catalogs.pricing_parity.enforcement

import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadline
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineSource.DERIVED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineSource.STORED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEligibilityResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEligibilityResolver.deadlinesDueByToday
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEligibilityResolver.deadlinesDueOnDay
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEligibilityResolver.keepBrandsInCurrentOutreachRound
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val EMAIL_CAP_MONTHS = 2

private val NOW = DateTime.parse("2026-10-08T17:45:00Z")
private val START_OF_TODAY = DateTime.parse("2026-10-08T00:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementEligibilityResolverTest {
    private val clock = TestClock().apply { setNow(NOW) }
    private val settings = mockk<Settings>()
    private val msrpEmailSendTrackingService = mockk<MsrpEmailSendTrackingService>()

    @BeforeEach
    fun setUp() {
        every { settings.get(MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS) } returns EMAIL_CAP_MONTHS.toLong()
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 4])
    fun `deadlines due on day keep deadlines on the UTC calendar day that many days from today`(
        daysBeforeDeadline: Int,
    ) {
        val startOfDueDay = START_OF_TODAY.plusDays(daysBeforeDeadline)
        val brandDueAtStartOfDay = Token.generate<BRAND>()
        val brandDueAtEndOfDay = Token.generate<BRAND>()
        val brandDueTheDayBefore = Token.generate<BRAND>()
        val brandDueTheDayAfter = Token.generate<BRAND>()

        val dueDeadlines = deadlinesDueOnDay(
            clock = clock,
            deadlinesByBrandToken = mapOf(
                brandDueAtStartOfDay to deadlineAt(startOfDueDay),
                brandDueAtEndOfDay to deadlineAt(startOfDueDay.plusDays(1).minusMillis(1)),
                brandDueTheDayBefore to deadlineAt(startOfDueDay.minusMillis(1)),
                brandDueTheDayAfter to deadlineAt(startOfDueDay.plusDays(1)),
            ),
            daysBeforeDeadline = daysBeforeDeadline,
        )

        assertThat(dueDeadlines.keys).containsExactlyInAnyOrder(brandDueAtStartOfDay, brandDueAtEndOfDay)
    }

    @Test
    fun `deadlines due by today keep deadlines on today's UTC calendar day or earlier`() {
        val brandDueDaysAgo = Token.generate<BRAND>()
        val brandDueLaterToday = Token.generate<BRAND>()
        val brandDueTomorrow = Token.generate<BRAND>()

        val dueDeadlines = deadlinesDueByToday(
            clock = clock,
            deadlinesByBrandToken = mapOf(
                brandDueDaysAgo to deadlineAt(START_OF_TODAY.minusDays(3)),
                brandDueLaterToday to deadlineAt(START_OF_TODAY.plusDays(1).minusMillis(1)),
                brandDueTomorrow to deadlineAt(START_OF_TODAY.plusDays(1)),
            ),
        )

        assertThat(dueDeadlines.keys).containsExactlyInAnyOrder(brandDueDaysAgo, brandDueLaterToday)
    }

    @Test
    fun `current outreach round keeps brands whose outreach is within the cap and not after their deadline`() {
        val brandInRound = Token.generate<BRAND>()
        val brandWithoutOutreach = Token.generate<BRAND>()
        val brandWithOutreachBeforeCap = Token.generate<BRAND>()
        val brandWithDeadlineBeforeOutreach = Token.generate<BRAND>()
        val deadlinesByBrandToken = mapOf(
            brandInRound to deadlineAt(NOW.plusDays(4)),
            brandWithoutOutreach to deadlineAt(NOW.plusDays(4)),
            brandWithOutreachBeforeCap to deadlineAt(NOW.plusDays(4)),
            brandWithDeadlineBeforeOutreach to deadlineAt(NOW.minusDays(20)),
        )
        every {
            msrpEmailSendTrackingService.getLastSentAtByBrand(
                brandTokens = deadlinesByBrandToken.keys,
                emailType = MsrpEmailType.ENFORCEMENT_OUTREACH,
            )
        } returns mapOf(
            brandInRound to NOW.minusDays(4),
            brandWithOutreachBeforeCap to NOW.minusMonths(EMAIL_CAP_MONTHS).minusDays(1),
            brandWithDeadlineBeforeOutreach to NOW.minusDays(10),
        )

        val brandsInRound = keepBrandsInCurrentOutreachRound(
            settings = settings,
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            deadlinesByBrandToken = deadlinesByBrandToken,
        )

        assertThat(brandsInRound.keys).containsExactly(brandInRound)
    }

    @Test
    fun `current outreach round of an open cycle starts on the UTC day the cycle's window started`() {
        val windowStart = NOW.minusDays(80).plusSeconds(1)
        val brandWithOutreachBeforeCapInCycle = Token.generate<BRAND>()
        val brandWithOutreachEarlierOnWindowStartDay = Token.generate<BRAND>()
        val brandWithOutreachFromEarlierRound = Token.generate<BRAND>()
        val deadlinesByBrandToken = mapOf(
            brandWithOutreachBeforeCapInCycle to deadlineAt(NOW.plusDays(4), openCycleWindowStart = windowStart),
            brandWithOutreachEarlierOnWindowStartDay to deadlineAt(NOW.plusDays(4), openCycleWindowStart = windowStart),
            brandWithOutreachFromEarlierRound to deadlineAt(NOW.plusDays(4), openCycleWindowStart = NOW.minusDays(5)),
        )
        every {
            msrpEmailSendTrackingService.getLastSentAtByBrand(
                brandTokens = deadlinesByBrandToken.keys,
                emailType = MsrpEmailType.ENFORCEMENT_OUTREACH,
            )
        } returns mapOf(
            brandWithOutreachBeforeCapInCycle to windowStart.plusMinutes(1),
            brandWithOutreachEarlierOnWindowStartDay to windowStart.minusMillis(300),
            brandWithOutreachFromEarlierRound to NOW.minusDays(6),
        )

        val brandsInRound = keepBrandsInCurrentOutreachRound(
            settings = settings,
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            deadlinesByBrandToken = deadlinesByBrandToken,
        )

        assertThat(brandsInRound.keys).containsExactlyInAnyOrder(
            brandWithOutreachBeforeCapInCycle,
            brandWithOutreachEarlierOnWindowStartDay,
        )
    }

    @Test
    fun `current outreach round is empty without reading sends when no deadline is given`() {
        val brandsInRound = keepBrandsInCurrentOutreachRound(
            settings = settings,
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            deadlinesByBrandToken = mapOf(),
        )

        assertThat(brandsInRound).isEmpty()
    }

    @Test
    fun `sent in round removes brands sent the email since their round started`() {
        val windowStart = NOW.minusDays(80)
        val brandSentWithinCap = Token.generate<BRAND>()
        val brandSentBeforeCap = Token.generate<BRAND>()
        val brandNeverSent = Token.generate<BRAND>()
        val brandSentEarlierInLongCycle = Token.generate<BRAND>()
        val brandSentInEarlierRoundWithinCap = Token.generate<BRAND>()
        val deadlinesByBrandToken = mapOf(
            brandSentWithinCap to deadlineAt(NOW),
            brandSentBeforeCap to deadlineAt(NOW),
            brandNeverSent to deadlineAt(NOW),
            brandSentEarlierInLongCycle to deadlineAt(NOW, openCycleWindowStart = windowStart),
            brandSentInEarlierRoundWithinCap to deadlineAt(NOW, openCycleWindowStart = NOW.minusDays(5)),
        )
        every {
            msrpEmailSendTrackingService.getLastSentAtByBrand(
                brandTokens = deadlinesByBrandToken.keys,
                emailType = MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED,
            )
        } returns mapOf(
            brandSentWithinCap to NOW.minusDays(10),
            brandSentBeforeCap to NOW.minusMonths(EMAIL_CAP_MONTHS).minusDays(1),
            brandSentEarlierInLongCycle to windowStart.plusDays(8),
            brandSentInEarlierRoundWithinCap to NOW.minusDays(6),
        )

        val notYetSent = MsrpEnforcementEligibilityResolver.excludeBrandsSentInRound(
            settings = settings,
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            deadlinesByBrandToken = deadlinesByBrandToken,
            emailType = MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED,
        )

        assertThat(notYetSent).containsExactlyInAnyOrder(
            brandSentBeforeCap,
            brandNeverSent,
            brandSentInEarlierRoundWithinCap,
        )
    }

    @Test
    fun `sent in round is empty without reading sends when no deadline is given`() {
        val notYetSent = MsrpEnforcementEligibilityResolver.excludeBrandsSentInRound(
            settings = settings,
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            deadlinesByBrandToken = mapOf(),
            emailType = MsrpEmailType.ENFORCEMENT_REMINDER_FIRST,
        )

        assertThat(notYetSent).isEmpty()
    }

    @Test
    fun `round start is the start of the open cycle window's UTC day, or the email cap without an open cycle`() {
        val windowStart = DateTime.parse("2026-09-01T20:30:00-07:00")

        assertThat(MsrpEnforcementEligibilityResolver.roundStart(settings, clock, openCycleWindowStart = windowStart))
            .isEqualTo(DateTime.parse("2026-09-02T00:00:00Z"))
        assertThat(MsrpEnforcementEligibilityResolver.roundStart(settings, clock, openCycleWindowStart = null))
            .isEqualTo(NOW.minusMonths(EMAIL_CAP_MONTHS))
    }

    private fun deadlineAt(deadlineAt: DateTime, openCycleWindowStart: DateTime? = null): MsrpEnforcementDeadline =
        MsrpEnforcementDeadline(
            deadlineAt = deadlineAt,
            source = if (openCycleWindowStart == null) DERIVED else STORED,
            openCycleWindowStart = openCycleWindowStart,
        )
}
