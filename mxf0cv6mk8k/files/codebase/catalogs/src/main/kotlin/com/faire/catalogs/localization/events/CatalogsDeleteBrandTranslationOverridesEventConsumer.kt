package com.faire.catalogs.localization.events

import com.faire.catalogs.client.events.DeleteBrandTranslationOverridesEvent
import com.faire.catalogs.localization.jobs.DeleteProductTranslationOverridesForProductAndLocaleJob
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsDeleteBrandTranslationOverridesEventConsumer @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) :
    BatchEventConsumer<DeleteBrandTranslationOverridesEvent> {
    override fun consumeBatch(events: List<DeleteBrandTranslationOverridesEvent>) {
        val jobs = events
            .flatMap { event ->
                transactor.callReplicaReadOnly { session ->
                    ProductQueries.findProductTokensByBrandTokenForBrand(
                        session = session,
                        brandToken = event.brandToken,
                    )
                }.map { productToken ->
                    DeleteProductTranslationOverridesForProductAndLocaleJob(
                        productToken = productToken,
                        localeKey = event.localeKey,
                    )
                }
            }
        jobPublisher.publishInBatch(jobs)
    }
}
