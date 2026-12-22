package com.faire.catalogs.products.taxonomy_predictor

import com.faire.catalogs.products.taxonomy_predictor.service.StoredProductTaxonomyTypePredictor
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class ProductTaxonomyTypePredictionJob(
    val productToken: Token<PRODUCT>,
    val source: ProductCreationSource,
    val overrideExistingTaxonomyType: Boolean? = false,
) : MqJob

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
class ProductTaxonomyTypePredictionJobHandler @Inject internal constructor(
    private val storedProductTaxonomyTypePredictor: StoredProductTaxonomyTypePredictor,
) : JobHandler<ProductTaxonomyTypePredictionJob> {
    override fun handle(job: ProductTaxonomyTypePredictionJob): JobRun {
        storedProductTaxonomyTypePredictor.predictAndApply(
            productToken = job.productToken,
            source = job.source,
            overrideExistingTaxonomyType = job.overrideExistingTaxonomyType == true,
        )
        return JobRun.done()
    }
}
