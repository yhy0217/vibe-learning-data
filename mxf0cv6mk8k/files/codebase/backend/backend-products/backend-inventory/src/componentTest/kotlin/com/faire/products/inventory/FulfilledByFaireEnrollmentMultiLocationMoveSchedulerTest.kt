package com.faire.products.inventory

import com.faire.brands.BrandFbfStatusChangedEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.jobqueue.TestJobPublisher
import com.faire.products.inventory.FulfilledByFaireMultiLocationMoveEnqueuedMetric.TriggeredBy
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireEnrollmentMultiLocationMoveSchedulerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .withClassUnderTest(FulfilledByFaireEnrollmentMultiLocationMoveScheduler::class)
        .build()

    @Inject
    private lateinit var scheduler: FulfilledByFaireEnrollmentMultiLocationMoveScheduler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private val brandToken: Token<BRAND> = Token.generate()

    @Test
    fun `enqueues a delayed move when a brand enrolls`() {
        scheduler.consumeBatch(
            listOf(
                BrandFbfStatusChangedEvent(brandToken, FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US),
                BrandFbfStatusChangedEvent(brandToken, FulfilledByFaireStatusType.ENROLLED_WITHOUT_BENEFITS_US),
            ),
        )

        assertThat(delayedJobs()).containsExactly(
            MoveFulfilledByFaireBrandToMultiLocationJob(brandToken = brandToken, dryRun = false),
        )
        assertEnqueuedMetric(TriggeredBy.STATUS_CHANGED_TO_ENROLLED)
    }

    @Test
    fun `enqueues a delayed move when a brand pre-enrolls`() {
        scheduler.consumeBatch(
            listOf(BrandFbfStatusChangedEvent(brandToken, FulfilledByFaireStatusType.PRE_ENROLLED)),
        )

        assertThat(delayedJobs()).containsExactly(
            MoveFulfilledByFaireBrandToMultiLocationJob(brandToken = brandToken, dryRun = false),
        )
        assertEnqueuedMetric(TriggeredBy.STATUS_CHANGED_TO_PRE_ENROLLED)
    }

    @Test
    fun `does not enqueue a move when a brand leaves Fulfilled by Faire`() {
        scheduler.consumeBatch(
            listOf(BrandFbfStatusChangedEvent(brandToken, FulfilledByFaireStatusType.NOT_ENROLLED)),
        )

        assertThat(delayedJobs()).isEmpty()
    }

    private fun assertEnqueuedMetric(triggeredBy: TriggeredBy) {
        assertThatMetric(FulfilledByFaireMultiLocationMoveEnqueuedMetric)
            .withLabels(
                FulfilledByFaireMultiLocationMoveEnqueuedMetric.Labels.TRIGGERED_BY withValue triggeredBy,
                FulfilledByFaireMultiLocationMoveEnqueuedMetric.Labels.DRY_RUN withValue false,
            )
            .hasCountOf(1)
    }

    private fun delayedJobs(): List<MoveFulfilledByFaireBrandToMultiLocationJob> =
        jobPublisher.delayedJobs<MoveFulfilledByFaireBrandToMultiLocationJob>()
}
