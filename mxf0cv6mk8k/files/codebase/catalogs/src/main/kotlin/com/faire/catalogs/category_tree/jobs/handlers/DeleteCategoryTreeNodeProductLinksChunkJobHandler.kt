package com.faire.catalogs.category_tree.jobs.handlers

import com.faire.catalogs.category_tree.jobs.DeleteCategoryTreeNodeProductLinksChunkJob
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeProductQueries
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class DeleteCategoryTreeNodeProductLinksChunkJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<DeleteCategoryTreeNodeProductLinksChunkJob> {
    override fun handle(job: DeleteCategoryTreeNodeProductLinksChunkJob): JobRun {
        transactor.callPrimary { session ->
            val links = CategoryTreeNodeProductQueries.getUndeletedByIds(session, job.ids)
            for (link in links) {
                link.deleted = true
                session.update(link)
            }
        }
        return JobRun.done()
    }
}
