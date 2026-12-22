package com.faire.catalogs.localization.events

import com.faire.catalogs.localization.jobs.CatalogsUpdateMachineTranslatedEnglishFieldJob
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toTokenOrNull
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.translator.TranslationCompletedEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)
private val machineTranslatedEnglishFields = setOf(
    LocalizableField.PRODUCTS__NAME,
    LocalizableField.PRODUCTS__DESCRIPTION,
)

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsTranslationCompletedEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<TranslationCompletedEvent> {
    override fun consumeBatch(events: List<TranslationCompletedEvent>) {
        val jobs = events.mapNotNull { event ->
            if (event.locale != LocaleKey.ENGLISH || event.field !in machineTranslatedEnglishFields) {
                return@mapNotNull null
            }

            val productToken = event.rootEntityId.toTokenOrNull<PRODUCT>()
            if (productToken == null) {
                logger.warn("Translation completed write-back: invalid product token ${event.rootEntityId}")
                return@mapNotNull null
            }

            CatalogsUpdateMachineTranslatedEnglishFieldJob(
                productToken = productToken,
                field = event.field,
                translatedText = event.translatedText,
                version = event.version,
            )
        }
        jobPublisher.publishInBatch(jobs)
    }
}
