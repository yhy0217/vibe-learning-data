// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.taxonomy

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

internal object BackendProductTaxonomyModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<TaxonomyPredictionReviewJob>()
                .queueName("taxonomy-prediction-review-job")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<TaxonomyPredictionReviewJobHandler>()
                .defaultConsumerCount(5)
                .maxAttempts(15)
                .buildModule(),
        )
    }
}
