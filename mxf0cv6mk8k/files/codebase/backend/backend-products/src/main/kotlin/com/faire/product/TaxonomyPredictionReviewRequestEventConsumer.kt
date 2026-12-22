// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.client.events.taxonomy_prediction.TaxonomyPredictionReviewRequestEvent
import com.faire.core.event.SingleEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.taxonomy.TaxonomyPredictionReviewJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Creates feedback requests for predictions or corrections that need to be reviewed by humans.
 *
 * Note that this is a single event consumer, because the events are created shortly after the products are created or
 * updated. This means that products may not be replicated yet, therefore batch processing might not be efficient. We
 * don't yet have a good way to partially retry a batch of events.
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyPredictionReviewRequestEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) : SingleEventConsumer<TaxonomyPredictionReviewRequestEvent> {
    override fun consume(event: TaxonomyPredictionReviewRequestEvent) {
        jobPublisher.publish(
            TaxonomyPredictionReviewJob(
                productToken = event.productToken,
                taxonomyTypeToken = event.taxonomyTypeToken,
                source = event.source,
                suggestedTaxonomyTypeToken = event.suggestedTaxonomyTypeToken,
                guaranteed = event.guaranteed,
            ),
        )
    }
}
