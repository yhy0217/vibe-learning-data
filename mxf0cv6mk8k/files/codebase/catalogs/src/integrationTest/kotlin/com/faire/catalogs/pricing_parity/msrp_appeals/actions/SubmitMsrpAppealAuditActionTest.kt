package com.faire.catalogs.pricing_parity.msrp_appeals.actions

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isNotFound
import com.faire.api.isUnavailable
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_appeals.MsrpAppealsTestFixtures
import com.faire.catalogs.pricing_parity.msrp_appeals.endpoint.SubmitMsrpAppealAuditAction
import com.faire.catalogs.pricing_parity.msrp_appeals.jobs.SubmitMsrpAppealJob
import com.faire.catalogs.settings.MsrpReviewSettings.ENABLE_MSRP_APPEAL_SUBMIT_FLOW_260728
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.MSRP_BRAND_LEVEL_APPEALS_260921
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealProductOptionDecisionEnum.MsrpAppealProductOptionDecision
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealProductOptionResolution
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpAppealAuditRequest
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SubmitMsrpAppealAuditActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var msrpAppealsTestFixtures: MsrpAppealsTestFixtures

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var admin: AdminUserTester

    @BeforeEach
    fun setUp() {
        admin = adminUserTesterFactory.create()
        settingsMutator.writeSingleValue(setting = MSRP_BRAND_LEVEL_APPEALS_260921, value = false)
    }

    @Test
    fun `applies the decision to the brand's open issues without a job when brand-level appeals are on`() {
        settingsMutator.writeSingleValue(setting = MSRP_BRAND_LEVEL_APPEALS_260921, value = true)
        settingsMutator.writeSingleValue(setting = MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT, value = 0.5)
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 2)
        val midReviewPendingToken = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()
        val appealToken = seedAppeal(brandToken = brandToken, assignedPriceTokens = assignedPriceTokens)

        admin.action<SubmitMsrpAppealAuditAction>()
            .submitMsrpAppealAudit(
                SubmitMsrpAppealAuditRequest(
                    appealToken = appealToken.id,
                    adminComment = "Brand evidence checks out.",
                    optionResolutions = listOf(
                        accept(assignedPriceTokens[0]),
                        reject(assignedPriceTokens[1]),
                    ),
                ),
            )

        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            with(MsrpViolationAppealQueries.findByToken(session, appealToken)) {
                assertThat(decision).isEqualTo(CatalogMsrpAppealDecision.APPROVED)
                assertThat(decidedByUserToken).isEqualTo(admin.userToken)
                assertThat(adminNote).isEqualTo("Brand evidence checks out.")
            }
            val statusByToken = ProductUniverseProductOptionPriceQueries.findByBrandAndTokens(
                session = session,
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = assignedPriceTokens + midReviewPendingToken,
            ).associate { it.token to it.status }
            assertThat(statusByToken).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    assignedPriceTokens[0] to ProductUniverseProductOptionPriceStatus.REJECTED,
                    assignedPriceTokens[1] to ProductUniverseProductOptionPriceStatus.PENDING,
                    midReviewPendingToken to ProductUniverseProductOptionPriceStatus.REJECTED,
                ),
            )
        }
    }

    @Test
    fun `derives an APPROVED decision when the accepted share meets the threshold`() {
        settingsMutator.writeSingleValue(setting = MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT, value = 0.5)
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 2)
        val appealToken = seedAppeal(brandToken = brandToken, assignedPriceTokens = assignedPriceTokens)

        admin.action<SubmitMsrpAppealAuditAction>()
            .submitMsrpAppealAudit(
                SubmitMsrpAppealAuditRequest(
                    appealToken = appealToken.id,
                    adminComment = "Brand evidence checks out.",
                    optionResolutions = listOf(
                        accept(assignedPriceTokens[0]),
                        reject(assignedPriceTokens[1]),
                    ),
                ),
            )

        val published = jobPublisher.publishedJobs<SubmitMsrpAppealJob>()
        assertThat(published).hasSize(1)
        with(published.single()) {
            assertThat(this.appealToken).isEqualTo(appealToken)
            assertThat(decision).isEqualTo(CatalogMsrpAppealDecision.APPROVED)
            assertThat(decidedByUserToken).isEqualTo(admin.userToken)
            assertThat(adminComment).isEqualTo("Brand evidence checks out.")
            assertThat(optionResolutions).isEqualTo(
                mapOf(
                    assignedPriceTokens[0] to MsrpAppealProductOptionOutcome.ACCEPTED,
                    assignedPriceTokens[1] to MsrpAppealProductOptionOutcome.REJECTED,
                ),
            )
        }
    }

    @Test
    fun `derives a REJECTED decision when the accepted share is below the threshold`() {
        settingsMutator.writeSingleValue(setting = MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT, value = 0.7)
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 2)
        val appealToken = seedAppeal(brandToken = brandToken, assignedPriceTokens = assignedPriceTokens)

        admin.action<SubmitMsrpAppealAuditAction>()
            .submitMsrpAppealAudit(
                SubmitMsrpAppealAuditRequest(
                    appealToken = appealToken.id,
                    optionResolutions = listOf(
                        accept(assignedPriceTokens[0]),
                        reject(assignedPriceTokens[1]),
                    ),
                ),
            )

        val published = jobPublisher.publishedJobs<SubmitMsrpAppealJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().decision).isEqualTo(CatalogMsrpAppealDecision.REJECTED)
    }

    @Test
    fun `does not require a decision for prices that were not selected for agent review`() {
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 1)
        val unassignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 2)
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = assignedPriceTokens + unassignedPriceTokens,
            selectedForReviewPriceTokens = assignedPriceTokens,
        )

        admin.action<SubmitMsrpAppealAuditAction>()
            .submitMsrpAppealAudit(
                SubmitMsrpAppealAuditRequest(
                    appealToken = appealToken.id,
                    optionResolutions = listOf(accept(assignedPriceTokens.single())),
                ),
            )

        val published = jobPublisher.publishedJobs<SubmitMsrpAppealJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().optionResolutions.keys).containsExactly(assignedPriceTokens.single())
    }

    @Test
    fun `rejects a submission that leaves an assigned option unreviewed`() {
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 2)
        val appealToken = seedAppeal(brandToken = brandToken, assignedPriceTokens = assignedPriceTokens)

        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(
                    SubmitMsrpAppealAuditRequest(
                        appealToken = appealToken.id,
                        optionResolutions = listOf(accept(assignedPriceTokens[0])),
                    ),
                )
        }.isBadRequest(
            "Every assigned product option must be reviewed, missing: ${assignedPriceTokens[1].id}",
        )
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    @Test
    fun `rejects a submission that reviews an option not assigned to the appeal`() {
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 1)
        val appealToken = seedAppeal(brandToken = brandToken, assignedPriceTokens = assignedPriceTokens)
        val foreignPriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()

        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(
                    SubmitMsrpAppealAuditRequest(
                        appealToken = appealToken.id,
                        optionResolutions = listOf(
                            accept(assignedPriceTokens.single()),
                            accept(foreignPriceToken),
                        ),
                    ),
                )
        }.isBadRequest(
            "Some reviewed product options are not assigned to this appeal: ${foreignPriceToken.id}",
        )
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    @Test
    fun `rejects an option resolution without a decision`() {
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 1)
        val appealToken = seedAppeal(brandToken = brandToken, assignedPriceTokens = assignedPriceTokens)

        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(
                    SubmitMsrpAppealAuditRequest(
                        appealToken = appealToken.id,
                        optionResolutions = listOf(
                            MsrpAppealProductOptionResolution(
                                productUniverseProductOptionPriceToken = assignedPriceTokens.single().id,
                            ),
                        ),
                    ),
                )
        }.isBadRequest("decision must be ACCEPTED or REJECTED on every option resolution")
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    @Test
    fun `rejects an option resolution repeating a price token`() {
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 1)
        val appealToken = seedAppeal(brandToken = brandToken, assignedPriceTokens = assignedPriceTokens)

        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(
                    SubmitMsrpAppealAuditRequest(
                        appealToken = appealToken.id,
                        optionResolutions = listOf(
                            accept(assignedPriceTokens.single()),
                            reject(assignedPriceTokens.single()),
                        ),
                    ),
                )
        }.isBadRequest("option resolutions must not repeat a productUniverseProductOptionPriceToken")
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    @Test
    fun `rejects a request without an appeal token`() {
        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(SubmitMsrpAppealAuditRequest())
        }.isBadRequest("appealToken is required")
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    @Test
    fun `rejects an admin comment that exceeds 500 characters`() {
        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(
                    SubmitMsrpAppealAuditRequest(
                        appealToken = Token.generate<MSRP_REVIEW_AUDIT_APPEAL>().id,
                        adminComment = "x".repeat(501),
                    ),
                )
        }.isBadRequest("adminComment must not exceed 500 characters")
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    @Test
    fun `returns 404 for a non-existent appeal token`() {
        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(
                    SubmitMsrpAppealAuditRequest(appealToken = Token.generate<MSRP_REVIEW_AUDIT_APPEAL>().id),
                )
        }.isNotFound("MSRP appeal not found")
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    @Test
    fun `returns 409 when the appeal already has a decision`() {
        val brandToken = Token.generate<BRAND>()
        val assignedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 1)
        val appealToken = seedAppeal(brandToken = brandToken, assignedPriceTokens = assignedPriceTokens)
        msrpAppealsTestFixtures.decideAppeal(
            appealToken = appealToken,
            decision = CatalogMsrpAppealDecision.APPROVED,
        )

        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(
                    SubmitMsrpAppealAuditRequest(
                        appealToken = appealToken.id,
                        optionResolutions = listOf(accept(assignedPriceTokens.single())),
                    ),
                )
        }.isConflict("Appeal already has decision set to APPROVED")
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    @Test
    fun `rejects with 503 when the MSRP appeal submit flow is disabled`() {
        settingsMutator.writeSingleValue(setting = ENABLE_MSRP_APPEAL_SUBMIT_FLOW_260728, value = false)

        assertThatThrownBy {
            admin.action<SubmitMsrpAppealAuditAction>()
                .submitMsrpAppealAudit(
                    SubmitMsrpAppealAuditRequest(appealToken = Token.generate<MSRP_REVIEW_AUDIT_APPEAL>().id),
                )
        }.isUnavailable("MSRP appeal submit flow is not enabled.")
        assertThat(jobPublisher.publishedJobs<SubmitMsrpAppealJob>()).isEmpty()
    }

    private fun seedAppeal(
        brandToken: Token<BRAND>,
        assignedPriceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        return msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = assignedPriceTokens,
            selectedForReviewPriceTokens = assignedPriceTokens,
        )
    }

    private fun accept(priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>): MsrpAppealProductOptionResolution =
        MsrpAppealProductOptionResolution(
            productUniverseProductOptionPriceToken = priceToken.id,
            decision = MsrpAppealProductOptionDecision.MSRP_APPEAL_PRODUCT_OPTION_DECISION_ACCEPTED,
        )

    private fun reject(priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>): MsrpAppealProductOptionResolution =
        MsrpAppealProductOptionResolution(
            productUniverseProductOptionPriceToken = priceToken.id,
            decision = MsrpAppealProductOptionDecision.MSRP_APPEAL_PRODUCT_OPTION_DECISION_REJECTED,
        )
}
