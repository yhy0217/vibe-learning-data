package com.faire.catalogs.pricing_parity.enforcement

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.MsrpEnforcementIssueScope
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries.EgregiousPendingStampRow
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementIssueDeadlines
import com.faire.catalogs.pricing_parity.enforcement.service.OptionCountsByDeadline
import com.faire.catalogs.pricing_parity.enforcement.service.ProductCountsByDeadline
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val RESOLUTION_DEADLINE_DAYS = 8

private val WINDOW_START = DateTime.parse("2026-10-06T16:30:00Z")
private val STORED_DEADLINE_AT = DateTime.parse("2026-10-28T23:59:59Z")
private val BRAND_TOKEN = Token.generate<BRAND>()

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementIssueDeadlinesTest {

    @Test
    fun `an unstamped row has no deadline`() {
        assertThat(issueDeadlines(openCycle(actionDeadlineAt = STORED_DEADLINE_AT)).deadlineOf(null)).isNull()
        assertThat(issueDeadlines(openCycle = null).deadlineOf(null)).isNull()
    }

    @Test
    fun `a stamped row is due its stamp plus the resolution window when the brand has no open cycle`() {
        assertThat(issueDeadlines(openCycle = null).deadlineOf(WINDOW_START))
            .isEqualTo(WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS))
    }

    @Test
    fun `a stamped row is due its stamp plus the resolution window when the open cycle has no stored deadline`() {
        assertThat(issueDeadlines(openCycle(actionDeadlineAt = null)).deadlineOf(WINDOW_START))
            .isEqualTo(WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS))
    }

    @Test
    fun `a row stamped in the open cycle takes the stored deadline`() {
        val issueDeadlines = issueDeadlines(openCycle(actionDeadlineAt = STORED_DEADLINE_AT))

        assertThat(issueDeadlines.deadlineOf(WINDOW_START)).isEqualTo(STORED_DEADLINE_AT)
        assertThat(issueDeadlines.deadlineOf(WINDOW_START.plusDays(1))).isEqualTo(STORED_DEADLINE_AT)
    }

    @Test
    fun `a stored deadline earlier than the row's own window does not pull the row's deadline in`() {
        val issueDeadlines = issueDeadlines(openCycle(actionDeadlineAt = WINDOW_START.plusDays(3)))

        assertThat(issueDeadlines.deadlineOf(WINDOW_START)).isEqualTo(WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS))
    }

    @Test
    fun `a row stamped late in an extended open cycle keeps its own window when that ends after the stored deadline`() {
        val lateReadyForActionsAt = WINDOW_START.plusDays(15)
        val issueDeadlines = issueDeadlines(openCycle(actionDeadlineAt = WINDOW_START.plusDays(20)))

        assertThat(issueDeadlines.deadlineOf(lateReadyForActionsAt)).isEqualTo(WINDOW_START.plusDays(23))
    }

    @Test
    fun `a row stamped before the open cycle keeps its own deadline`() {
        val olderWaveReadyForActionsAt = WINDOW_START.minusDays(90)
        val issueDeadlines = issueDeadlines(openCycle(actionDeadlineAt = STORED_DEADLINE_AT))

        assertThat(issueDeadlines.deadlineOf(olderWaveReadyForActionsAt))
            .isEqualTo(olderWaveReadyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS))
    }

    @Test
    fun `a row is not past its deadline when unstamped or until the deadline itself`() {
        val issueDeadlines = issueDeadlines(openCycle = null)
        val deadline = WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS)

        assertThat(issueDeadlines.isNotPastDeadline(null, now = deadline)).isTrue()
        assertThat(issueDeadlines.isNotPastDeadline(WINDOW_START, now = deadline.minusSeconds(1))).isTrue()
        assertThat(issueDeadlines.isNotPastDeadline(WINDOW_START, now = deadline)).isFalse()
    }

    @Test
    fun `a stored deadline keeps a cycle row not past its deadline beyond the stamped window`() {
        val issueDeadlines = issueDeadlines(openCycle(actionDeadlineAt = STORED_DEADLINE_AT))

        assertThat(issueDeadlines.isNotPastDeadline(WINDOW_START, now = STORED_DEADLINE_AT.minusSeconds(1))).isTrue()
        assertThat(issueDeadlines.isNotPastDeadline(WINDOW_START, now = STORED_DEADLINE_AT)).isFalse()
    }

    @Test
    fun `the earliest upcoming deadline ignores unstamped rows and deadlines that have passed`() {
        val issueDeadlines = issueDeadlines(openCycle = null)
        val now = WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS)
        val laterReadyForActionsAt = WINDOW_START.plusDays(2)
        val latestReadyForActionsAt = WINDOW_START.plusDays(5)

        assertThat(
            issueDeadlines.earliestUpcomingDeadline(
                readyForActionsAts = listOf(null, WINDOW_START, latestReadyForActionsAt, laterReadyForActionsAt),
                now = now,
            ),
        ).isEqualTo(laterReadyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS))
        assertThat(issueDeadlines.earliestUpcomingDeadline(listOf(null, WINDOW_START), now = now)).isNull()
    }

    @Test
    fun `the latest passed deadline includes one reached exactly now and ignores unstamped rows and later ones`() {
        val issueDeadlines = issueDeadlines(openCycle = null)
        val dueNowReadyForActionsAt = WINDOW_START.plusDays(2)
        val now = dueNowReadyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS)
        val upcomingReadyForActionsAt = WINDOW_START.plusDays(5)

        assertThat(
            issueDeadlines.latestPassedDeadline(
                readyForActionsAts = listOf(null, WINDOW_START, upcomingReadyForActionsAt, dueNowReadyForActionsAt),
                now = now,
            ),
        ).isEqualTo(now)
        assertThat(issueDeadlines.latestPassedDeadline(listOf(null, upcomingReadyForActionsAt), now = now)).isNull()
    }

    @Test
    fun `the latest passed deadline of a cycle row is its stored deadline`() {
        val issueDeadlines = issueDeadlines(openCycle(actionDeadlineAt = STORED_DEADLINE_AT))

        assertThat(issueDeadlines.latestPassedDeadline(listOf(WINDOW_START), now = STORED_DEADLINE_AT.minusSeconds(1)))
            .isNull()
        assertThat(issueDeadlines.latestPassedDeadline(listOf(WINDOW_START), now = STORED_DEADLINE_AT))
            .isEqualTo(STORED_DEADLINE_AT)
    }

    @Test
    fun `the issue scope adds the open cycle's window when the cycle has a stored deadline`() {
        val capturedAtCutoff = WINDOW_START.plusDays(20)

        assertThat(issueDeadlines(openCycle(actionDeadlineAt = STORED_DEADLINE_AT)).issueScope(capturedAtCutoff))
            .isEqualTo(MsrpEnforcementIssueScope(capturedAtCutoff = capturedAtCutoff, openCycleWindowStart = WINDOW_START))
    }

    @Test
    fun `the issue scope is the capture lookback alone without an open cycle that has a stored deadline`() {
        val capturedAtCutoff = WINDOW_START.plusDays(20)
        val lookbackOnly = MsrpEnforcementIssueScope(capturedAtCutoff = capturedAtCutoff, openCycleWindowStart = null)

        assertThat(issueDeadlines(openCycle(actionDeadlineAt = null)).issueScope(capturedAtCutoff))
            .isEqualTo(lookbackOnly)
        assertThat(issueDeadlines(openCycle = null).issueScope(capturedAtCutoff)).isEqualTo(lookbackOnly)
    }

    @Test
    fun `product counts by deadline put unstamped rows before the deadline and count each product once per side`() {
        val issueDeadlines = issueDeadlines(openCycle = null)
        val now = WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS)
        val preDeadlineProduct = Token.generate<PRODUCT>()
        val unstampedProduct = Token.generate<PRODUCT>()
        val postDeadlineProduct = Token.generate<PRODUCT>()
        val bothSidesProduct = Token.generate<PRODUCT>()

        val counts = issueDeadlines.productCountsByDeadline(
            rows = listOf(
                stampRow(preDeadlineProduct, readyForActionsAt = WINDOW_START.plusDays(1)),
                stampRow(preDeadlineProduct, readyForActionsAt = WINDOW_START.plusDays(2)),
                stampRow(unstampedProduct, readyForActionsAt = null),
                stampRow(postDeadlineProduct, readyForActionsAt = WINDOW_START),
                stampRow(bothSidesProduct, readyForActionsAt = WINDOW_START),
                stampRow(bothSidesProduct, readyForActionsAt = WINDOW_START.plusDays(1)),
            ),
            now = now,
        )

        assertThat(counts).isEqualTo(ProductCountsByDeadline(preDeadlineProductCount = 3, postDeadlineProductCount = 2))
    }

    @Test
    fun `product counts by deadline keep a cycle row before the deadline until the stored deadline`() {
        val issueDeadlines = issueDeadlines(openCycle(actionDeadlineAt = STORED_DEADLINE_AT))
        val rows = listOf(stampRow(Token.generate(), readyForActionsAt = WINDOW_START))

        assertThat(issueDeadlines.productCountsByDeadline(rows, now = STORED_DEADLINE_AT.minusSeconds(1)))
            .isEqualTo(ProductCountsByDeadline(preDeadlineProductCount = 1, postDeadlineProductCount = 0))
        assertThat(issueDeadlines.productCountsByDeadline(rows, now = STORED_DEADLINE_AT))
            .isEqualTo(ProductCountsByDeadline(preDeadlineProductCount = 0, postDeadlineProductCount = 1))
    }

    @Test
    fun `product counts by deadline are zero without rows`() {
        assertThat(issueDeadlines(openCycle = null).productCountsByDeadline(listOf(), now = WINDOW_START))
            .isEqualTo(ProductCountsByDeadline(preDeadlineProductCount = 0, postDeadlineProductCount = 0))
    }

    @Test
    fun `option counts by deadline count each option once per side, not each row`() {
        val issueDeadlines = issueDeadlines(openCycle = null)
        val now = WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS)
        val product = Token.generate<PRODUCT>()
        val preDeadlineOption = Token.generate<PRODUCT_OPTION>()
        val unstampedOption = Token.generate<PRODUCT_OPTION>()
        val postDeadlineOption = Token.generate<PRODUCT_OPTION>()
        val bothSidesOption = Token.generate<PRODUCT_OPTION>()

        val counts = issueDeadlines.optionCountsByDeadline(
            rows = listOf(
                stampRow(product, WINDOW_START.plusDays(1), productOptionToken = preDeadlineOption),
                stampRow(product, WINDOW_START.plusDays(2), productOptionToken = preDeadlineOption),
                stampRow(product, readyForActionsAt = null, productOptionToken = unstampedOption),
                stampRow(product, WINDOW_START, productOptionToken = postDeadlineOption),
                stampRow(product, WINDOW_START.minusDays(1), productOptionToken = postDeadlineOption),
                stampRow(product, WINDOW_START, productOptionToken = bothSidesOption),
                stampRow(product, WINDOW_START.plusDays(1), productOptionToken = bothSidesOption),
            ),
            now = now,
        )

        assertThat(counts).isEqualTo(OptionCountsByDeadline(preDeadlineOptionCount = 3, postDeadlineOptionCount = 2))
    }

    @Test
    fun `option counts by deadline are zero without rows`() {
        assertThat(issueDeadlines(openCycle = null).optionCountsByDeadline(listOf(), now = WINDOW_START))
            .isEqualTo(OptionCountsByDeadline(preDeadlineOptionCount = 0, postDeadlineOptionCount = 0))
    }

    private fun stampRow(
        productToken: Token<PRODUCT>,
        readyForActionsAt: DateTime?,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
    ): EgregiousPendingStampRow =
        EgregiousPendingStampRow(
            brandToken = BRAND_TOKEN,
            productToken = productToken,
            productOptionToken = productOptionToken,
            readyForActionsAt = readyForActionsAt,
            capturedAt = WINDOW_START,
        )

    private fun issueDeadlines(openCycle: BrandPricingIssueCycle?): MsrpEnforcementIssueDeadlines =
        MsrpEnforcementIssueDeadlines(
            openEnforcementCycle = openCycle,
            resolutionDeadlineDays = RESOLUTION_DEADLINE_DAYS,
        )

    private fun openCycle(actionDeadlineAt: DateTime?): BrandPricingIssueCycle = BrandPricingIssueCycle(
        token = Token.generate<BRAND_PRICING_ISSUE_CYCLE>(),
        brandToken = Token.generate<BRAND>(),
        program = MSRP_ENFORCEMENT,
        windowStart = WINDOW_START,
        windowEnd = null,
        closeReason = null,
        cooldownStartsAt = null,
        actionDeadlineAt = actionDeadlineAt,
        countAsViolation = false,
    )
}
