package com.faire.catalogs.category

import com.faire.catalogs.category.jobs.UpdateCategoryTreeNodeProductsJob
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyTypeUpdater
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class UpdateCategoryTreeNodeProductsJobHandler @Inject constructor(
    private val productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater,
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
) : JobHandler<UpdateCategoryTreeNodeProductsJob> {
    override fun handle(job: UpdateCategoryTreeNodeProductsJob): JobRun {
        return transactor.callPrimary { session ->
            val dbProduct = productFetcher.findByToken(session, job.productToken)

            val taxonomyTypeToken = dbProduct.taxonomyTypeToken
            if (taxonomyTypeToken != null) {
                productTaxonomyTypeUpdater.createOrUpdateCategoryTreeNodeProducts(
                    session = session,
                    productToken = job.productToken,
                    taxonomyTypeToken = taxonomyTypeToken,
                )
                JobRun.done()
            } else {
                JobRun.skip("Product with token ${job.productToken} does not have a taxonomy type assigned.")
            }
        }
    }
}
