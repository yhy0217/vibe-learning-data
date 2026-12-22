package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewOutputJob
import com.faire.catalogs.pricing_parity.msrp_review.task.MsrpReviewOutputTask
import com.faire.catalogs.settings.MsrpReviewSettings
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewOutputTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var auditTestHelper: MsrpReviewAuditTestHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    private val baseTime: DateTime = DateTime.parse("2026-06-01T12:00:00Z")

    @BeforeEach
    fun setUp() {
        clock.setNow(baseTime)
        settingsMutator.writeSingleValue(MsrpReviewSettings.MSRP_REVIEW_OUTPUT_DELAY_HOURS, 24)
    }

    @Test
    fun `skips paused, ready-for-brand, wrong-state, and cool-off audits`() {
        val eligibleToken = auditTestHelper.createAudit(Token.generate(), MsrpReviewAuditState.REVIEWS_COMPLETED, reviewsCompletedAt = baseTime.minusHours(30))
        val pausedToken = auditTestHelper.createAudit(Token.generate(), MsrpReviewAuditState.REVIEWS_COMPLETED, reviewsCompletedAt = baseTime.minusHours(30))
        val readyToken = auditTestHelper.createAudit(Token.generate(), MsrpReviewAuditState.REVIEWS_COMPLETED, reviewsCompletedAt = baseTime.minusHours(30))
        auditTestHelper.createAudit(Token.generate(), MsrpReviewAuditState.REVIEWS_COMPLETED, reviewsCompletedAt = baseTime.minusHours(12))
        auditTestHelper.createAudit(Token.generate(), MsrpReviewAuditState.IN_INITIAL_REVIEW)
        transactor.callPrimary { session ->
            MsrpReviewAuditQueries.findByToken(session, pausedToken).isPaused = true
            MsrpReviewAuditQueries.findByToken(session, readyToken).readyForBrandAt = baseTime.minusHours(1)
        }

        taskRunner.runTask<MsrpReviewOutputTask>()

        val publishedAuditTokens = jobPublisher.takePublishedJobs<MsrpReviewOutputJob>().map { it.auditToken }
        assertThat(publishedAuditTokens).containsExactly(eligibleToken)
    }

    @Test
    fun `publishes one job per eligible audit respecting output delay`() {
        val eligibleToken = auditTestHelper.createAudit(Token.generate(), MsrpReviewAuditState.REVIEWS_COMPLETED, reviewsCompletedAt = baseTime.minusHours(30))
        auditTestHelper.createAudit(Token.generate(), MsrpReviewAuditState.REVIEWS_COMPLETED, reviewsCompletedAt = baseTime.minusHours(12))

        taskRunner.runTask<MsrpReviewOutputTask>()

        val jobs = jobPublisher.takePublishedJobs<MsrpReviewOutputJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().auditToken).isEqualTo(eligibleToken)
    }
}
