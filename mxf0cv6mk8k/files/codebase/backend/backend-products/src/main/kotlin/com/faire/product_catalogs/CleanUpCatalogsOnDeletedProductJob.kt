package com.faire.product_catalogs

import com.faire.brand.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.castAs
import com.faire.product.DbBackendProduct
import com.faire.product_catalogs.persistence.ProductCatalogQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CleanUpCatalogsOnDeletedProductJob(
    val brandToken: Token<BRAND>,
    val productIds: List<Id<DbBackendProduct>>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class CleanUpCatalogsOnDeletedProductJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<CleanUpCatalogsOnDeletedProductJob> {
    override fun handle(job: CleanUpCatalogsOnDeletedProductJob): JobRun {
        transactor.callPrimary { session ->
            val brandId = BrandQueries.referenceIdFromToken(session, job.brandToken)
            val dbProductCatalogs = ProductCatalogQueries.findAllByBrandId(session, brandId)
            val productIdsAsLongs = job.productIds.mapToSet { it.castAs<DbBackendProduct>() }

            for (dbProductCatalog in dbProductCatalogs) {
                dbProductCatalog.products.removeAll { it.id in productIdsAsLongs }
                session.update(dbProductCatalog)
            }
        }

        return JobRun.done()
    }
}
