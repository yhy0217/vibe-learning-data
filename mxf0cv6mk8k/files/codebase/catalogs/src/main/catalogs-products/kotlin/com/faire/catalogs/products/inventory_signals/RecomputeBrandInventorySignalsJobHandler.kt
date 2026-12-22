package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_BRAND_FAN_OUT_PAGE_SIZE
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsJob
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsPageJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.yawn.pagination.PageNumber
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

/** Paginates a brand's non-deleted options and publishes one [RecomputeBrandInventorySignalsPageJob] per page. */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RecomputeBrandInventorySignalsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : JobHandler<RecomputeBrandInventorySignalsJob> {

    override fun handle(job: RecomputeBrandInventorySignalsJob): JobRun {
        val pageSize = settings.get(INVENTORY_SIGNAL_BRAND_FAN_OUT_PAGE_SIZE).coerceAtLeast(1)
        var totalOptions = 0
        var pageJobsPublished = 0

        var pageNumber = PageNumber.starting()
        do {
            val optionTokens = transactor.callPrimaryReadOnly { session ->
                ProductOptionQueries.getPaginatedNonDeletedOptionTokensByBrandToken(
                    session = session,
                    brandToken = job.brandToken,
                    page = pageNumber / pageSize,
                )
            }
            if (optionTokens.isNotEmpty()) {
                jobPublisher.publish(
                    RecomputeBrandInventorySignalsPageJob(
                        brandToken = job.brandToken,
                        productOptionTokens = optionTokens,
                    ),
                )
                totalOptions += optionTokens.size
                pageJobsPublished++
            }
            pageNumber = pageNumber.next()
        } while (optionTokens.size == pageSize)

        logger.info(
            message = "Fanned out inventory signal recomputes for brand",
            metadata = mapOf(
                "brandToken" to job.brandToken.id,
                "optionCount" to totalOptions.toString(),
                "pageJobsPublished" to pageJobsPublished.toString(),
            ),
        )
        return JobRun.done()
    }
}
