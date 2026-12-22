package com.faire.carts.issues

import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class IdentifyStaleCartItemsJobPreprocessor @Inject constructor() :
    JobsPendingPublishPreprocessor<IdentifyStaleCartItemsJob> {
    override fun prepublish(jobs: List<JobWithDelay<IdentifyStaleCartItemsJob>>): List<JobWithDelay<IdentifyStaleCartItemsJob>> {
        return jobs.groupBy { (job, delay) ->
            JobWithDelay(
                job = job.copy(
                    triggerSource = CartItemIssueTriggerSource.OTHER,
                    priceChange = null,
                    inventoryChange = null,
                    triggerSourceCounts = mapOf(),
                ),
                delay = delay,
            )
        }.values.map { group ->
            val first = group.first()
            if (group.size == 1) return@map first

            val counts = mutableMapOf<CartItemIssueTriggerSource, Int>()
            for (entry in group) {
                for ((source, count) in entry.job.sourceCounts()) {
                    counts[source] = (counts[source] ?: 0) + count
                }
            }
            val sources = group.map { it.job }
            JobWithDelay(
                job = first.job.copy(
                    triggerSource = counts.keys.singleOrNull() ?: CartItemIssueTriggerSource.MIXED,
                    priceChange = sources.map { it.priceChange }.distinct().singleOrNull(),
                    inventoryChange = sources.map { it.inventoryChange }.distinct().singleOrNull(),
                    triggerSourceCounts = counts,
                ),
                delay = first.delay,
            )
        }
    }
}
