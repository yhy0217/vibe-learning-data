package com.faire.layout.homepage.page_generation

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.RetailerMqJob

/**
 * Triggers running [com.faire.layout.RetailerLayoutCalculatorService.publishLayoutGenerationJobs]
 * inside the layout service for a given retailer.
 *
 * Published by [LayoutGenerationJobsRequestedEventConsumer] off of the monolith-emitted
 * `PublishLayoutGenerationJobsRequestedEvent`. Running the work as a [RetailerMqJob] (rather than
 * directly in the consumer) lets the handler establish a retailer-scoped action context so
 * action-scoped collaborators (like `LayoutPromotionalEventFilterCriteriaProvider`) can resolve
 * `LayoutRetailer` and produce insider-aware filter criteria — matching what the monolith just
 * did.
 */
class LayoutGenerationJobsRequestedJob(
    private val retailerToken: Token<RETAILER>,
    val localeKey: String,
) : RetailerMqJob() {
    override fun retailerToken(): Token<RETAILER> = retailerToken
}
