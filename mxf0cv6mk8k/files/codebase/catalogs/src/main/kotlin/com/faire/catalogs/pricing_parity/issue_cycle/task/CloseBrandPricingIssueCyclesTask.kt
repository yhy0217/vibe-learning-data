package com.faire.catalogs.pricing_parity.issue_cycle.task

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.pricing_parity.issue_cycle.jobs.CloseBrandPricingIssueCycleJob
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
import com.faire.settings.Settings
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)
private const val OPEN_CYCLE_PAGE_SIZE = 500
private const val PUBLISH_BATCH_SIZE = 500

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class CloseBrandPricingIssueCyclesTask @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val transactor: Transactor,
) : Task {
    override fun doWork() {
        val mode = settings.get(BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE)
        if (mode == MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_OFF ||
            mode == MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_UNKNOWN
        ) {
            return
        }
        val cycleTokens = transactor.callReplicaReadOnly { session ->
            buildList {
                BrandPricingIssueCycleQueries.doPaginatedOpenCycleRows(session, OPEN_CYCLE_PAGE_SIZE) { page ->
                    page.filter { it.metadata.cooldownBlockExpiresAt != null }.mapTo(this) { it.token }
                }
            }
        }
        cycleTokens.chunked(PUBLISH_BATCH_SIZE).forEach { chunk ->
            jobPublisher.publishInBatch(chunk.map { CloseBrandPricingIssueCycleJob(cycleToken = it) })
        }
        logger.info(
            "close_brand_pricing_issue_cycles_task_completed",
            CustomLogDetails.metadata("jobCount" to cycleTokens.size, "mode" to mode.name),
        )
    }
}
