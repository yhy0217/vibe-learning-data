package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.jobqueue.TestJobPublisher

/**
 * Clears every job type published on the content sync fan-out/backfill paths, shared by tests that
 * assert on which content sync jobs get (re-)published across multiple actions in one test.
 */
internal fun TestJobPublisher.clearContentSyncJobs() {
    clearJobs<FaireProductContentChangedJob>()
    clearJobs<FaireProductScopedContentChangedJob>()
    clearJobs<FaireProductImagesChangedJob>()
    clearJobs<FaireProductScopedImagesChangedJob>()
}
