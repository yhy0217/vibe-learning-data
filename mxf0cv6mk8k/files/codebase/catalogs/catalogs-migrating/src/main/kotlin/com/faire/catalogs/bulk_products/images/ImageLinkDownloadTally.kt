package com.faire.catalogs.bulk_products.images

/**
 * Keeps a product's commit-pass PETE totals comparable with the download metric. Feed it the same outcomes
 * as the metric, after duplicate failures are excluded, and use enum names so the breakdowns contain no URLs.
 */
class ImageLinkDownloadTally {
    var llmXpEnabled: Boolean = false
    var downloadedCount: Int = 0
        private set
    var failedCount: Int = 0
        private set
    val linkCount: Int get() = downloadedCount + failedCount

    private val failureReasonCounts = mutableMapOf<String, Int>()
    private val failureHostCounts = mutableMapOf<String, Int>()
    val failedByReason: Map<String, Int> get() = failureReasonCounts
    val failedByHost: Map<String, Int> get() = failureHostCounts

    fun record(hostClass: String, failureReason: String?) {
        if (failureReason == null) {
            downloadedCount++
        } else {
            failedCount++
            failureReasonCounts[failureReason] = failureReasonCounts.getOrElse(failureReason) { 0 } + 1
            failureHostCounts[hostClass] = failureHostCounts.getOrElse(hostClass) { 0 } + 1
        }
    }
}
