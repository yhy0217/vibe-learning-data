package com.faire.layout

import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.generation.LayoutCalculatorV2Job
import com.faire.layout_compiler.LayoutElementRefreshTracker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
class LayoutCalculatorV2JobHandler @Inject internal constructor(
    private val layoutService: LayoutService,
    private val clock: Clock,
    private val layoutElementRefreshTracker: LayoutElementRefreshTracker,
) : JobHandler<LayoutCalculatorV2Job> {

    override fun handle(job: LayoutCalculatorV2Job): JobRun {
        val lastRefresh = layoutElementRefreshTracker.getRefreshDate(
            identifier = job.identifier,
            displayPage = job.displayPage,
        )
        if (lastRefresh?.isBefore(clock.currentDateTime().minusHours(job.refreshThresholdHours)) == true
            || lastRefresh?.isEqual(clock.currentDateTime().minusHours(job.refreshThresholdHours)) == true
            || lastRefresh == null
        ) {
            layoutService.generatePageLayout(
                displayPage = job.displayPage,
                identifier = job.identifier.toToken<TokenType.RETAILER>().id,
                recommenderClassesToRefresh = job.recommenderClassesToUpdate?.split(RECOMMENDER_CLASS_NAME_SEPARATOR)?.toSet(),
            )
        }
        return JobRun.done()
    }
    companion object {
        const val RECOMMENDER_CLASS_NAME_SEPARATOR = ","
    }
}
