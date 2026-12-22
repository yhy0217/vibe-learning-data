package com.faire.catalogs.web_bridge.search.sync

import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.catalogs.web_bridge.service.search.sync.WebBridgeProductSearchIndexRefresher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job handler for [WebBridgeProductSearchIndexUpdateJob].
 *
 * Processes index update jobs by delegating to the [WebBridgeProductSearchIndexRefresher].
 */
@TagProductArea(ProductArea.WEB_BRIDGE)
@Singleton
internal class WebBridgeProductSearchIndexUpdateJobHandler @Inject constructor(
    private val indexRefresher: WebBridgeProductSearchIndexRefresher,
) : JobHandler<WebBridgeProductSearchIndexUpdateJob> {

    override fun handle(job: WebBridgeProductSearchIndexUpdateJob): JobRun {
        val brandToken = job.brandToken

        when (job.updateType) {
            UpdateType.DELETE -> {
                indexRefresher.deleteFromIndex(job.pageOptionTokens)
            }
            UpdateType.MARK_SKIPPED -> {
                indexRefresher.markAsSkipped(job.pageOptionTokens)
            }
            UpdateType.FULL_SYNC -> {
                indexRefresher.refreshAllBrandProducts(brandToken)
            }
        }

        return JobRun.done()
    }
}
