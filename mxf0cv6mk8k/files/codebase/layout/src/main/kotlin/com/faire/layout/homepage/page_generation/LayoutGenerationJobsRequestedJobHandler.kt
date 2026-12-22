package com.faire.layout.homepage.page_generation

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.RetailerLayoutCalculatorService
import com.faire.layout.retailers.RetailerTokenDataContainer
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Handles [LayoutGenerationJobsRequestedJob] inside the layout service. Seeds the
 * layout-side [RetailerTokenDataContainer] from the job's retailer token before invoking
 * [RetailerLayoutCalculatorService.publishLayoutGenerationJobs] so action-scoped collaborators
 * (notably `LayoutPromotionalEventFilterCriteriaProvider`) resolve `LayoutRetailer` and pick up
 * insider-aware promotional event filtering, just like the monolith does in its request scope.
 *
 * The job itself is a [com.faire.core.jobqueue.RetailerMqJob], which already seeds the generic
 * `CurrentUser` entity into the action scope; we additionally seed the layout-specific container
 * because `LayoutPromotionalEventFilterCriteriaProvider` reads from that chain.
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
class LayoutGenerationJobsRequestedJobHandler @Inject internal constructor(
    private val retailerTokenDataContainerProvider: ActionScopedOptional<RetailerTokenDataContainer>,
    private val retailerLayoutCalculatorService: RetailerLayoutCalculatorService,
) : JobHandler<LayoutGenerationJobsRequestedJob> {
    override fun handle(job: LayoutGenerationJobsRequestedJob): JobRun {
        retailerTokenDataContainerProvider.getIfInScope()?.retailerToken = job.retailerToken()

        val localeKey = LocaleKey.parseOrNull(job.localeKey) ?: LocaleKey.ENGLISH
        retailerLayoutCalculatorService.publishLayoutGenerationJobs(
            retailerToken = job.retailerToken(),
            localeKey = localeKey,
        )
        return JobRun.done()
    }
}
