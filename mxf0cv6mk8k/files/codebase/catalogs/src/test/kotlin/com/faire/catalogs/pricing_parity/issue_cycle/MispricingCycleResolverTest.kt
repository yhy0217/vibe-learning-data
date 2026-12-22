package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_ACTION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.PARTIAL_DOWNRANK
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.POST_DEADLINE_REMEDIATE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.DEADLINE
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.NOW
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.determineCloseDetails
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.exceedsViolationPercentThreshold
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.issuesAfterLastClose
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.issuesForProgram
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val PAST_DEADLINE: DateTime = NOW.minusDays(1)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingCycleResolverTest {
    @Test
    fun `issues after last close keeps every row when nothing has closed`() {
        val issues = listOf(
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(readyForActionsAt = NOW.minusDays(40)),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(),
        )

        assertThat(issuesAfterLastClose(issues, lastClosedWindowEnd = null)).isEqualTo(issues)
    }

    @Test
    fun `issues after last close keeps rows whose ready stamp or capture is after the close`() {
        val lastClose = NOW.minusDays(10)
        val readyAfter = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
            capturedAt = NOW.minusDays(20),
            readyForActionsAt = NOW.minusDays(9),
        )
        val capturedAfter = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
            capturedAt = NOW.minusDays(9),
            readyForActionsAt = null,
        )
        val readyBefore = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
            capturedAt = NOW.minusDays(20),
            readyForActionsAt = NOW.minusDays(11),
        )
        val capturedAtClose = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(capturedAt = lastClose, readyForActionsAt = null)

        val inScope = issuesAfterLastClose(listOf(readyAfter, capturedAfter, readyBefore, capturedAtClose), lastClose)

        assertThat(inScope).containsExactly(readyAfter, capturedAfter)
    }

    @Test
    fun `issues for program selects rows by source, issue type and egregiousness`() {
        val egregiousOverpriced = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true)
        val nonEgregiousOverpriced = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = false)
        val egregiousAmazonOverpriced = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(source = AMAZON, isEgregious = true)
        val egregiousAmazonUnderpriced =
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(source = AMAZON, issueType = UNDERPRICED, isEgregious = true)
        val egregiousUnderpriced = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(issueType = UNDERPRICED, isEgregious = true)
        val nonEgregiousUnderpriced = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
            issueType = UNDERPRICED,
            isEgregious = false,
        )
        val issues = listOf(
            egregiousOverpriced,
            nonEgregiousOverpriced,
            egregiousAmazonOverpriced,
            egregiousAmazonUnderpriced,
            egregiousUnderpriced,
            nonEgregiousUnderpriced,
        )

        assertThat(issuesForProgram(issues, WSP_ENFORCEMENT)).isEmpty()
        assertThat(issuesForProgram(issues, MSRP_ENFORCEMENT))
            .containsExactly(egregiousOverpriced, nonEgregiousOverpriced)
        assertThat(issuesForProgram(issues, AMAZON_ENFORCEMENT)).containsExactly(egregiousAmazonOverpriced)
        assertThat(issuesForProgram(issues, OVERPRICE_REMEDIATION)).containsExactly(nonEgregiousOverpriced)
        assertThat(issuesForProgram(issues, UNDERPRICE_REMEDIATION)).containsExactly(nonEgregiousUnderpriced)
    }

    @Test
    fun `exceeds violation percent threshold only when issue products are strictly above 20 percent of the catalog`() {
        assertThat(exceedsViolationPercentThreshold(issueProductCount = 0, catalogProductCount = 5)).isFalse()
        assertThat(exceedsViolationPercentThreshold(issueProductCount = 1, catalogProductCount = 5)).isFalse()
        assertThat(exceedsViolationPercentThreshold(issueProductCount = 2, catalogProductCount = 5)).isTrue()
        assertThat(exceedsViolationPercentThreshold(issueProductCount = 1, catalogProductCount = 0)).isFalse()
    }

    @Test
    fun `all remediated before the deadline closes at the deadline with cooldown`() {
        val decision = determineCloseDetailsNow(hasUnresolved = false, hasRemediated = true, deadline = DEADLINE)

        assertThat(decision).isEqualTo(
            CloseOpenCycle(
                windowEnd = DEADLINE,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = DEADLINE,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `all remediated without a deadline closes now with cooldown`() {
        val decision = determineCloseDetailsNow(hasUnresolved = false, hasRemediated = true, deadline = null)

        assertThat(decision).isEqualTo(
            CloseOpenCycle(
                windowEnd = NOW,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = NOW,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `all remediated after the deadline closes now without cooldown`() {
        val decision = determineCloseDetailsNow(hasUnresolved = false, hasRemediated = true, deadline = PAST_DEADLINE)

        assertThat(decision).isEqualTo(
            CloseOpenCycle(
                windowEnd = NOW,
                closeReason = POST_DEADLINE_REMEDIATE,
                cooldownStartsAt = null,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `all remediated before the deadline and evaluated after it closes at the deadline with cooldown`() {
        val decision = determineCloseDetailsNow(
            hasUnresolved = false,
            hasRemediated = true,
            lastRemediatedAt = PAST_DEADLINE.minusHours(3),
            deadline = PAST_DEADLINE,
        )

        assertThat(decision).isEqualTo(
            CloseOpenCycle(
                windowEnd = PAST_DEADLINE,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = PAST_DEADLINE,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `all remediated exactly at the deadline counts as before the deadline`() {
        val decision = determineCloseDetailsNow(
            hasUnresolved = false,
            hasRemediated = true,
            lastRemediatedAt = PAST_DEADLINE,
            deadline = PAST_DEADLINE,
        )

        assertThat(decision?.closeReason).isEqualTo(ALL_REMEDIATED_BEFORE_DEADLINE)
    }

    @Test
    fun `last fix after the deadline closes at the last fix without cooldown`() {
        val lastRemediatedAt = PAST_DEADLINE.plusHours(3)
        val decision = determineCloseDetailsNow(
            hasUnresolved = false,
            hasRemediated = true,
            lastRemediatedAt = lastRemediatedAt,
            deadline = PAST_DEADLINE,
        )

        assertThat(decision).isEqualTo(
            CloseOpenCycle(
                windowEnd = lastRemediatedAt,
                closeReason = POST_DEADLINE_REMEDIATE,
                cooldownStartsAt = null,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `last remediated at is the latest status change among remediated issues`() {
        val latestFix = NOW.minusDays(1)
        val issues = listOf(
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(status = RESOLVED, statusChangedAt = NOW.minusDays(3)),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(status = REJECTED, statusChangedAt = latestFix),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(status = PENDING, statusChangedAt = NOW),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(status = PENDING, statusChangedAt = null),
        )

        assertThat(MispricingCycleResolver.lastRemediatedAt(issues)).isEqualTo(latestFix)
    }

    @Test
    fun `last remediated at is null when any remediated issue is missing its status change time`() {
        val issues = listOf(
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(status = RESOLVED, statusChangedAt = NOW.minusDays(3)),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(status = RESOLVED, statusChangedAt = null),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(status = PENDING, statusChangedAt = NOW),
        )

        assertThat(MispricingCycleResolver.lastRemediatedAt(issues)).isNull()
    }

    @Test
    fun `last remediated at is null without remediated issues`() {
        val issues = listOf(BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(status = PENDING, statusChangedAt = NOW))

        assertThat(MispricingCycleResolver.lastRemediatedAt(issues)).isNull()
    }

    @Test
    fun `unresolved issues before the deadline do not close`() {
        assertThat(determineCloseDetailsNow(hasUnresolved = true, hasRemediated = true, deadline = DEADLINE)).isNull()
    }

    @Test
    fun `nothing remediated before the deadline does not close`() {
        assertThat(determineCloseDetailsNow(hasUnresolved = false, hasRemediated = false, deadline = DEADLINE)).isNull()
    }

    @Test
    fun `unresolved issues without a deadline do not close`() {
        assertThat(determineCloseDetailsNow(hasUnresolved = true, hasRemediated = false, deadline = null)).isNull()
    }

    @Test
    fun `unresolved issues at the deadline close as partial downrank when the program downranks`() {
        val decision = determineCloseDetailsNow(hasUnresolved = true, hasRemediated = false, deadline = PAST_DEADLINE)

        assertThat(decision).isEqualTo(
            CloseOpenCycle(
                windowEnd = PAST_DEADLINE,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = PAST_DEADLINE,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `unresolved issues at the deadline close as no action when the program does not downrank`() {
        val decision = determineCloseDetailsNow(
            hasUnresolved = true,
            hasRemediated = false,
            deadline = PAST_DEADLINE,
            downrankAtDeadline = false,
        )

        assertThat(decision).isEqualTo(
            CloseOpenCycle(
                windowEnd = PAST_DEADLINE,
                closeReason = NO_ACTION,
                cooldownStartsAt = null,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `nothing unresolved or remediated at the deadline closes as no action`() {
        val decision = determineCloseDetailsNow(hasUnresolved = false, hasRemediated = false, deadline = PAST_DEADLINE)

        assertThat(decision).isEqualTo(
            CloseOpenCycle(
                windowEnd = PAST_DEADLINE,
                closeReason = NO_ACTION,
                cooldownStartsAt = null,
                countAsViolation = true,
            ),
        )
    }

    private fun determineCloseDetailsNow(
        hasUnresolved: Boolean,
        hasRemediated: Boolean,
        deadline: DateTime?,
        lastRemediatedAt: DateTime? = null,
        downrankAtDeadline: Boolean = true,
    ): CloseOpenCycle? {
        return determineCloseDetails(
            hasUnresolved = hasUnresolved,
            hasRemediated = hasRemediated,
            lastRemediatedAt = lastRemediatedAt,
            deadline = deadline,
            now = NOW,
            downrankAtDeadline = downrankAtDeadline,
            countAsViolation = true,
        )
    }
}
