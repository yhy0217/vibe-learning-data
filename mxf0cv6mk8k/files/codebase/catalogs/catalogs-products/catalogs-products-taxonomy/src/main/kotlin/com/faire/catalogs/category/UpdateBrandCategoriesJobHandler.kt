package com.faire.catalogs.category

import com.faire.catalogs.category.jobs.UpdateBrandCategoriesJob
import com.faire.catalogs.category.service.CategoryBrandProductCountCalculator
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeBrand
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeBrandQueries
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Writes a brand's category_tree_node_brands rows.
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class UpdateBrandCategoriesJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val calculator: CategoryBrandProductCountCalculator,
) : JobHandler<UpdateBrandCategoriesJob> {
    override fun handle(job: UpdateBrandCategoriesJob): JobRun {
        val productCounts = transactor.callReplicaReadOnly { session ->
            calculator.computeCategoryNodeProductCounts(session, job.brandToken)
        }

        transactor.callPrimary { session ->
            val existingRows = CategoryTreeNodeBrandQueries.findAllByBrandToken(session, job.brandToken)
            for (row in existingRows) {
                val count = productCounts[row.categoryTreeNodeToken]
                if (count != null) {
                    row.estimatedProductCount = count
                    row.deleted = false
                    session.update(row)
                } else if (!row.deleted) {
                    row.deleted = true
                    session.update(row)
                }
            }

            val existingNodeTokens = existingRows.mapToSet { it.categoryTreeNodeToken }
            for ((nodeToken, count) in productCounts) {
                if (nodeToken !in existingNodeTokens) {
                    session.save(DbCatalogCategoryTreeNodeBrand.create(job.brandToken, nodeToken, count))
                }
            }
        }
        return JobRun.done()
    }
}
