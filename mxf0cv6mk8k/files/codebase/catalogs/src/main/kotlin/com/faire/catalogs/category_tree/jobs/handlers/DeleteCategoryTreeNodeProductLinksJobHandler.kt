package com.faire.catalogs.category_tree.jobs.handlers

import com.faire.catalogs.category_tree.jobs.DeleteCategoryTreeNodeProductLinksChunkJob
import com.faire.catalogs.category_tree.jobs.DeleteCategoryTreeNodeProductLinksJob
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeProductQueries
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SCAN_SIZE = 5_000
private const val CHUNK_SIZE = 1_000

@Singleton
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class DeleteCategoryTreeNodeProductLinksJobHandler @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : JobHandler<DeleteCategoryTreeNodeProductLinksJob> {
    override fun handle(job: DeleteCategoryTreeNodeProductLinksJob): JobRun {
        val ids = transactor.callPrimaryReadOnly { session ->
            CategoryTreeNodeProductQueries.getIdsForCategoryTreeNodeAfter(
                session = session,
                categoryTreeNodeToken = job.categoryTreeNodeToken,
                lastId = job.lastId,
                limit = SCAN_SIZE,
            )
        }
        jobPublisher.publishInBatch(ids.chunked(CHUNK_SIZE).map { DeleteCategoryTreeNodeProductLinksChunkJob(it) })
        if (ids.size == SCAN_SIZE) {
            jobPublisher.publish(job.copy(lastId = ids.last()))
        }
        return JobRun.done()
    }
}
