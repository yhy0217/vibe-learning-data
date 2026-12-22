package com.faire.catalogs.localization.events

import com.faire.catalogs.client.events.OnDemandTranslationProducedEvent
import com.faire.catalogs.localization.jobs.CatalogsWriteOnDemandTranslationJob
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsOnDemandTranslationEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<OnDemandTranslationProducedEvent> {
    override fun consumeBatch(events: List<OnDemandTranslationProducedEvent>) {
        jobPublisher.publishInBatch(
            events.map { event ->
                CatalogsWriteOnDemandTranslationJob(
                    field = event.field,
                    entityToken = event.entityToken,
                    sourceLocaleKey = event.sourceLocaleKey,
                    targetLocaleKey = event.targetLocaleKey,
                    sourceHash = event.sourceHash,
                    translation = event.translation,
                    translationSource = event.translationSource,
                )
            },
        )
    }
}
