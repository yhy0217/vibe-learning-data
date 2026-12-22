package com.faire.carts.issues

import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Merges the [ForceRefreshCartJob]s published together for a cart, so a targeted refresh is never published next to a
 * cart-wide or brand-cart-wide refresh that already covers its items.
 */
@Singleton
internal class ForceRefreshCartJobPreprocessor @Inject constructor() : JobsPendingPublishPreprocessor<ForceRefreshCartJob> {
    override fun prepublish(jobs: List<JobWithDelay<ForceRefreshCartJob>>): List<JobWithDelay<ForceRefreshCartJob>> {
        return jobs.groupBy { it.delay to it.job.cartToken }
            .flatMap { (key, jobsForCart) ->
                mergeJobsForCart(jobsForCart.map { it.job }).map { JobWithDelay(job = it, delay = key.first) }
            }
    }

    private fun mergeJobsForCart(jobs: List<ForceRefreshCartJob>): List<ForceRefreshCartJob> {
        if (jobs.any { it.brandCartToken == null }) {
            return listOf(
                ForceRefreshCartJob(cartToken = jobs.first().cartToken, enqueuedAt = jobs.earliestEnqueuedAt()),
            )
        }
        return jobs.groupBy { it.brandCartToken }.values.map { jobsForBrandCart ->
            val cartItemTokens = if (jobsForBrandCart.any { it.cartItemTokens == null }) {
                null
            } else {
                jobsForBrandCart.flatMap { it.cartItemTokens.orEmpty() }.distinct()
                    .takeIf { it.size <= MAX_TARGETED_REFRESH_CART_ITEMS }
            }
            jobsForBrandCart.first().copy(cartItemTokens = cartItemTokens, enqueuedAt = jobsForBrandCart.earliestEnqueuedAt())
        }
    }

    private fun List<ForceRefreshCartJob>.earliestEnqueuedAt(): DateTime? = mapNotNull { it.enqueuedAt }.minByOrNull { it.millis }

    companion object {
        /** Above this many items a targeted refresh becomes a brand-cart-wide one, keeping the job message small. */
        const val MAX_TARGETED_REFRESH_CART_ITEMS = 500
    }
}
