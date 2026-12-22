package com.faire.catalogs.taxonomy

import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.ProductTaxonomyAttributeQueries
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class DeleteProductAttributeValueByIdsChunkJob(
    val idsChunk: List<Id<DbCatalogProductTaxonomyAttributeValue>>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class DeleteProductAttributeValueByIdsChunkJobHandler @Inject internal constructor(
    private val transactor: Transactor,
) : JobHandler<DeleteProductAttributeValueByIdsChunkJob> {
    override fun handle(job: DeleteProductAttributeValueByIdsChunkJob): JobRun {
        transactor.callPrimary { session ->
            val productAttributeValues = ProductTaxonomyAttributeQueries.findUndeletedByIds(session, job.idsChunk)

            // We only want to operate on the products for which we're the source of truth. For products
            // owned by the other service, we'll get the updated data back in replication events as they
            // do the same operation on their products.
            for (productAttributeValue in productAttributeValues) {
                productAttributeValue.deleted = true
                session.update(productAttributeValue)
            }
        }
        return JobRun.done()
    }
}
