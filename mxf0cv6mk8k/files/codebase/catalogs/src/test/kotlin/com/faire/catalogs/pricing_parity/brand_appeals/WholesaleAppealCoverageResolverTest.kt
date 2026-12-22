package com.faire.catalogs.pricing_parity.brand_appeals

import com.faire.catalogs.pricing_parity.brand_appeals.service.WholesaleAppealCoverageResolver
import com.faire.catalogs.pricing_parity.brand_appeals.service.WholesaleAppealCoverageResolver.AppealViolation
import com.faire.catalogs.pricing_parity.brand_appeals.service.WholesaleAppealCoverageResolver.AuditAppeal
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.VisibilityRestoration
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val DECIDED_AT = DateTime.parse("2026-12-09T15:00:00Z")
private val DELISTED_AT = DECIDED_AT.minusDays(5)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class WholesaleAppealCoverageResolverTest {

    @Test
    fun `counts distinct products with in-review violations while undecided`() {
        val product = Token.generate<PRODUCT>()
        val violations = listOf(
            violation(ViolationState.IN_REVIEW, productToken = product),
            violation(ViolationState.IN_REVIEW, productToken = product),
            violation(ViolationState.IN_REVIEW),
            violation(ViolationState.NEEDS_REVIEW),
        )

        val coverage = resolveSingle(decision = null, decidedAt = null, violations = violations)

        assertThat(coverage.productCount).isEqualTo(2L)
        assertThat(coverage.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `counts products resolved by an approval and reports restored visibility when one was delisted`() {
        val violations = listOf(
            violation(ViolationState.RESOLVED, ResolutionType.APPEALED, firstDelistedAt = DELISTED_AT),
            violation(ViolationState.RESOLVED, ResolutionType.APPEALED),
            violation(ViolationState.RESOLVED, ResolutionType.PRICES_FIXED, firstDelistedAt = DELISTED_AT),
        )

        val coverage = resolveSingle(AppealDecision.APPROVED, DECIDED_AT, violations)

        assertThat(coverage.productCount).isEqualTo(2L)
        assertThat(coverage.visibilityRestoration).isEqualTo(VisibilityRestoration.RESTORED)
    }

    @Test
    fun `does not report restored visibility when an approval resolved no delisted violation`() {
        val violations = listOf(
            violation(ViolationState.RESOLVED, ResolutionType.APPEALED),
            violation(ViolationState.RESOLVED, ResolutionType.PRICES_FIXED, firstDelistedAt = DELISTED_AT),
        )

        val coverage = resolveSingle(AppealDecision.APPROVED, DECIDED_AT, violations)

        assertThat(coverage.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `does not report restored visibility when any previously delisted product is still blocked`() {
        val stillBlockedProduct = Token.generate<PRODUCT>()
        val violations = listOf(
            violation(ViolationState.RESOLVED, ResolutionType.APPEALED, firstDelistedAt = DELISTED_AT),
            violation(
                ViolationState.RESOLVED,
                ResolutionType.APPEALED,
                firstDelistedAt = DELISTED_AT,
                productToken = stillBlockedProduct,
            ),
        )

        val coverage = resolveSingle(
            decision = AppealDecision.APPROVED,
            decidedAt = DECIDED_AT,
            violations = violations,
            blockedProductTokens = setOf(stillBlockedProduct),
        )

        assertThat(coverage.productCount).isEqualTo(2L)
        assertThat(coverage.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `counts products not resolved before a rejection, without restoring visibility`() {
        val violations = listOf(
            violation(ViolationState.DELISTED, firstDelistedAt = DELISTED_AT),
            violation(ViolationState.RESOLVED, ResolutionType.PRICES_FIXED, resolvedAt = DECIDED_AT),
            violation(ViolationState.RESOLVED, ResolutionType.PRICES_FIXED, resolvedAt = DECIDED_AT.minusDays(1)),
        )

        val coverage = resolveSingle(AppealDecision.REJECTED, DECIDED_AT, violations)

        assertThat(coverage.productCount).isEqualTo(2L)
        assertThat(coverage.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `reads a submission as in review while any audit's appeal is undecided, counting products across audits`() {
        val sharedProduct = Token.generate<PRODUCT>()
        val appeals = listOf(
            AuditAppeal(
                decision = AppealDecision.APPROVED,
                decidedAt = DECIDED_AT,
                violations = listOf(
                    violation(ViolationState.RESOLVED, ResolutionType.APPEALED, productToken = sharedProduct),
                    violation(ViolationState.RESOLVED, ResolutionType.APPEALED),
                ),
            ),
            AuditAppeal(
                decision = null,
                decidedAt = null,
                violations = listOf(
                    violation(ViolationState.IN_REVIEW, productToken = sharedProduct),
                    violation(ViolationState.IN_REVIEW),
                ),
            ),
        )

        val coverage = WholesaleAppealCoverageResolver.resolve(appeals, blockedProductTokens = setOf())

        with(coverage) {
            assertThat(decision).isNull()
            assertThat(decidedAt).isNull()
            assertThat(productCount).isEqualTo(3L)
            assertThat(visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
        }
    }

    @Test
    fun `reads a submission with an approved and a rejected audit appeal as rejected`() {
        val appeals = listOf(
            AuditAppeal(
                decision = AppealDecision.APPROVED,
                decidedAt = DECIDED_AT.minusHours(1),
                violations = listOf(
                    violation(ViolationState.RESOLVED, ResolutionType.APPEALED, firstDelistedAt = DELISTED_AT),
                ),
            ),
            AuditAppeal(
                decision = AppealDecision.REJECTED,
                decidedAt = DECIDED_AT,
                violations = listOf(violation(ViolationState.DELISTED, firstDelistedAt = DELISTED_AT)),
            ),
        )

        val coverage = WholesaleAppealCoverageResolver.resolve(appeals, blockedProductTokens = setOf())

        with(coverage) {
            assertThat(decision).isEqualTo(AppealDecision.REJECTED)
            assertThat(decidedAt).isEqualTo(DECIDED_AT)
            assertThat(productCount).isEqualTo(2L)
            assertThat(visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
        }
    }

    @Test
    fun `reads a submission as approved only when every audit's appeal is approved`() {
        val appeals = listOf(AppealDecision.APPROVED, AppealDecision.APPROVED).map { decision ->
            AuditAppeal(
                decision = decision,
                decidedAt = DECIDED_AT,
                violations = listOf(
                    violation(ViolationState.RESOLVED, ResolutionType.APPEALED, firstDelistedAt = DELISTED_AT),
                ),
            )
        }

        val coverage = WholesaleAppealCoverageResolver.resolve(appeals, blockedProductTokens = setOf())

        with(coverage) {
            assertThat(decision).isEqualTo(AppealDecision.APPROVED)
            assertThat(productCount).isEqualTo(2L)
            assertThat(visibilityRestoration).isEqualTo(VisibilityRestoration.RESTORED)
        }
    }

    private fun resolveSingle(
        decision: AppealDecision?,
        decidedAt: DateTime?,
        violations: List<AppealViolation>,
        blockedProductTokens: Set<Token<PRODUCT>> = setOf(),
    ): WholesaleAppealCoverageResolver.Coverage = WholesaleAppealCoverageResolver.resolve(
        appeals = listOf(AuditAppeal(decision = decision, decidedAt = decidedAt, violations = violations)),
        blockedProductTokens = blockedProductTokens,
    )

    private fun violation(
        violationState: ViolationState,
        resolutionType: ResolutionType? = null,
        resolvedAt: DateTime? = null,
        firstDelistedAt: DateTime? = null,
        productToken: Token<PRODUCT> = Token.generate(),
    ): AppealViolation = AppealViolation(
        productToken = productToken,
        violationState = violationState,
        resolutionType = resolutionType,
        resolvedAt = resolvedAt,
        firstDelistedAt = firstDelistedAt,
    )
}
