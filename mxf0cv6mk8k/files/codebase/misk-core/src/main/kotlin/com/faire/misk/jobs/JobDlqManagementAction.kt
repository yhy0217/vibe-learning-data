package com.faire.misk.jobs

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.core.jobqueue.DlxJobManager
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.core.DeleteJobsRequest
import com.faire.misk.core.DeleteJobsResponse
import com.faire.misk.core.DlqJobManagementServiceDeleteJobsBlockingServer
import com.faire.misk.core.DlqJobManagementServiceListDlqsBlockingServer
import com.faire.misk.core.DlqJobManagementServiceReenqueueJobsBlockingServer
import com.faire.misk.core.DlqJobManagementServiceScanJobsBlockingServer
import com.faire.misk.core.ListDlqsRequest
import com.faire.misk.core.ListDlqsResponse
import com.faire.misk.core.ReenqueueJobResponse
import com.faire.misk.core.ReenqueueJobsRequest
import com.faire.misk.core.ScanForJobsRequest
import com.faire.misk.core.ScanForJobsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.AWS_INFRA)
internal class JobDlqManagementAction @Inject constructor(
    private val dlxJobManager: DlxJobManager,
) : WebAction,
    DlqJobManagementServiceDeleteJobsBlockingServer,
    DlqJobManagementServiceScanJobsBlockingServer,
    DlqJobManagementServiceReenqueueJobsBlockingServer,
    DlqJobManagementServiceListDlqsBlockingServer {

    @BackendAccess
    @DoNotLogRequest
    override fun DeleteJobs(request: DeleteJobsRequest): DeleteJobsResponse {
        val queue = requireRequestNotNull(request.queue) { "queue is required" }
        val jobs = requireRequestNotNull(request.rawJobs) { "rawJobs is required" }

        return try {
            val numberOfJobsDeleted = dlxJobManager.delete(queue = queue, rawJobs = jobs, userName = request.userName)
            DeleteJobsResponse(numberOfJobsDeleted = numberOfJobsDeleted)
        } catch (t: IllegalArgumentException) {
            throw notFound(message = t.message)
        }
    }

    @BackendAccess
    @DoNotLogRequest
    override fun ReenqueueJobs(request: ReenqueueJobsRequest): ReenqueueJobResponse {
        val queue = requireRequestNotNull(request.queue) { "queue is required" }
        val jobs = requireRequestNotNull(request.rawJobs) { "rawJobs is required" }

        return try {
            val numberOfJobsReenqueued = dlxJobManager.reenqueue(queue = queue, rawJobs = jobs, userName = request.userName)
            ReenqueueJobResponse(numberOfJobsReenqueued = numberOfJobsReenqueued)
        } catch (t: IllegalArgumentException) {
            throw notFound(message = t.message)
        }
    }

    @BackendAccess
    @DoNotLogRequest
    override fun ScanJobs(request: ScanForJobsRequest): ScanForJobsResponse {
        val queue = requireRequestNotNull(request.queue) { "queue is required" }
        requireRequest(request.jobPropertiesToMatch.none { it.key == null }) {
            "jobPropertiesToMatch must have non-null keys"
        }

        return try {
            val scannedJobs = dlxJobManager.scan(queue, request.jobPropertiesToMatch.associate { it.key!! to it.value_ })
            ScanForJobsResponse(jobs = scannedJobs)
        } catch (t: IllegalArgumentException) {
            throw notFound(message = t.message)
        }
    }

    @BackendAccess
    @LogRequest
    override fun ListDlqs(request: ListDlqsRequest): ListDlqsResponse {
        return ListDlqsResponse(dlqNames = dlxJobManager.queueNames)
    }
}
