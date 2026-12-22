package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val MAX_REFETCH_JOBS_PUBLISHED_PER_SWEEP = 500
private const val MAX_COMPLETED_REQUESTS_DELETED_PER_SWEEP = 500
private val COMPLETED_REQUEST_RETENTION: Duration = Duration.ofDays(365)

internal class ShopifySellingPlanRefetchSweepJob : MqJob

@Singleton
@TagProductArea(ProductArea.PREORDERS)
@OperationalDoc(
    purpose = "Publishes a refetch job for every Shopify link with a due selling plan refetch request and deletes " +
        "completed requests older than the retention period.",
    failureImpact = "Due refetches and the retention delete wait for the next sweep, 15 minutes later.",
)
internal class ShopifySellingPlanRefetchSweepJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val refetchRequestPersistor: ShopifySellingPlanRefetchRequestPersistor,
) : JobHandler<ShopifySellingPlanRefetchSweepJob> {
    override fun handle(job: ShopifySellingPlanRefetchSweepJob): JobRun {
        val now = clock.currentInstant()
        val posLinkTokensWithDueRequests = transactor.callReplicaReadOnly { session ->
            ShopifySellingPlanRefetchRequestQueries.findDuePosLinkTokens(
                session = session,
                maxLastAttemptAtForDueRequestByAttemptCount = ShopifySellingPlanRefetchBackoffCalculator
                    .maxLastAttemptAtForDueRequestByAttemptCount(now),
                maxResults = MAX_REFETCH_JOBS_PUBLISHED_PER_SWEEP,
            )
        }
        jobPublisher.publishInBatch(
            posLinkTokensWithDueRequests.map { posLinkToken -> ShopifyBrandSellingPlanRefetchJob(posLinkToken = posLinkToken) },
        )

        transactor.callPrimary { session ->
            refetchRequestPersistor.deleteRequestsCompletedBefore(
                session = session,
                completedBefore = now - COMPLETED_REQUEST_RETENTION,
                maxRows = MAX_COMPLETED_REQUESTS_DELETED_PER_SWEEP,
            )
        }
        return JobRun.done()
    }
}
