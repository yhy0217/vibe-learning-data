package com.faire.catalogs.localization

import com.faire.catalogs.localization.jobs.CatalogsOnDemandTranslationRefinementJob
import com.faire.catalogs.localization.jobs.CatalogsWriteOnDemandTranslationJob
import com.faire.catalogs.localization.service.MachineTranslationTargetUpdatePolicy
import com.faire.catalogs.localization.service.MachineTranslationTargetUpdatePrecheck
import com.faire.catalogs.localization.service.OnDemandTranslationRefinementGate
import com.faire.catalogs.localization.service.OnDemandTranslationStalenessGuard
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric.Labels
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric.WriteBackOutcome
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toTokenOrNull
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityToken
import com.faire.localization.LocalizableField
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.resilience.Resilience
import com.faire.settings.LocalizationSetting.ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617
import com.faire.settings.Settings
import com.faire.translator.client.TranslationClient
import com.faire.translator.client.WriteTranslationForLocaleRequestData
import com.faire.translator.client.WriteTranslationStatus
import com.faire.translator.client.jobs.BumpEntityVersionJob
import com.faire.translator.client.machine_translations.NewLocaleTranslationRequester
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DYNAMO_WRITE_MAX_ATTEMPTS = 3
private const val DYNAMO_WRITE_INITIAL_INTERVAL_MS = 100L
private const val DYNAMO_WRITE_MAX_INTERVAL_MS = 2000L

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsWriteOnDemandTranslationJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val translationClient: TranslationClient,
    private val extractor: LocalizableStringExtractor,
    private val resilience: Resilience,
    private val newLocaleTranslationRequester: NewLocaleTranslationRequester,
) : JobHandler<CatalogsWriteOnDemandTranslationJob> {

    /** The persisted translation, or the reason nothing was persisted. */
    private sealed interface DescriptionWriteResult {
        data class Written(val translation: DbCatalogTranslation, val outcome: WriteBackOutcome) : DescriptionWriteResult
        data class Skipped(val outcome: WriteBackOutcome) : DescriptionWriteResult
    }

    /**
     * The transaction's outcome, plus the Dynamo request to issue once it commits (built inside the transaction
     * because it needs the product's entity version).
     */
    private data class TransactionResult(
        val outcome: WriteBackOutcome,
        val dynamoWriteRequest: WriteTranslationForLocaleRequestData? = null,
    )

    override fun handle(job: CatalogsWriteOnDemandTranslationJob): JobRun {
        val outcome = when (job.field) {
            LocalizableField.PRODUCTS__DESCRIPTION -> writeProductDescription(job)
            else -> {
                logger.warn("On-demand write-back: unsupported field ${job.field}")
                WriteBackOutcome.SKIPPED_UNSUPPORTED_FIELD
            }
        }

        OnDemandTranslationWriteBackMetric.increment(
            Labels.OUTCOME withValue outcome,
            Labels.TARGET_LANGUAGE withValue job.targetLocaleKey.language,
            Labels.TRANSLATION_SOURCE withValue job.translationSource,
        )
        if (OnDemandTranslationRefinementGate.shouldEnqueueAfterWriteBack(
                settings = settings,
                entityToken = job.entityToken,
                outcome = outcome,
                translationSource = job.translationSource,
                targetLocaleKey = job.targetLocaleKey,
            )
        ) {
            jobPublisher.publish(
                CatalogsOnDemandTranslationRefinementJob(
                    field = job.field,
                    entityToken = job.entityToken,
                    sourceLocaleKey = job.sourceLocaleKey,
                    targetLocaleKey = job.targetLocaleKey,
                    sourceHash = job.sourceHash,
                ),
            )
        }
        return JobRun.done()
    }

    private fun writeProductDescription(job: CatalogsWriteOnDemandTranslationJob): WriteBackOutcome {
        val productToken = job.entityToken.id.toTokenOrNull<PRODUCT>()
        if (productToken == null) {
            logger.warn("On-demand write-back: invalid product token ${job.entityToken}")
            return WriteBackOutcome.SKIPPED_INVALID_ENTITY_TOKEN
        }

        // The Dynamo write-back is a network call, so build its request inside the transaction (it needs the
        // product's entity version) but issue it after the transaction commits.
        val result = transactor.callPrimary { session ->
            val product = ProductQueries.findByTokenOrNull(session, productToken)
            if (product == null) {
                logger.warn("On-demand write-back: product ${productToken.id} not found")
                return@callPrimary TransactionResult(WriteBackOutcome.SKIPPED_ENTITY_NOT_FOUND)
            }

            val currentSourceLocaleKey = product.getOriginalLocaleId()?.let { LocaleKey.parseOrNull(it) }
            if (!OnDemandTranslationStalenessGuard.matchesCurrentSource(
                    product.getUntranslatedDescription(),
                    currentSourceLocaleKey,
                    job.sourceHash,
                    job.sourceLocaleKey,
                )
            ) {
                logger.info(
                    "On-demand write-back skipped: source changed since translation for " +
                        "${productToken.id} (${job.targetLocaleKey})",
                )
                return@callPrimary TransactionResult(WriteBackOutcome.SKIPPED_SOURCE_CHANGED)
            }

            val writeResult = writeDescriptionTranslation(
                session,
                product,
                LocalizableEntityToken(productToken),
                job,
            )
            val written = when (writeResult) {
                is DescriptionWriteResult.Skipped -> return@callPrimary TransactionResult(writeResult.outcome)
                is DescriptionWriteResult.Written -> writeResult
            }
            jobPublisher.publish(BumpEntityVersionJob.fromDbTranslation(session, written.translation))

            val dynamoWriteRequest = if (settings.get(ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617)) {
                val dynamoEntity = product as? DynamoLocalizableWriter
                dynamoEntity
                    ?.let { extractor.extract(it).keys.find { id -> id.field == job.field } }
                    ?.let { localizableStringId ->
                        WriteTranslationForLocaleRequestData(
                            localizableStringId = localizableStringId,
                            locale = job.targetLocaleKey,
                            text = job.translation,
                            source = job.translationSource,
                            version = product.version,
                        )
                    }
            } else {
                null
            }
            TransactionResult(written.outcome, dynamoWriteRequest)
        }

        val dynamoWriteRequest = result.dynamoWriteRequest
        if (dynamoWriteRequest != null) {
            writeToDynamoWithRetry(dynamoWriteRequest)
        }
        return result.outcome
    }

    private fun writeDescriptionTranslation(
        session: WriteSession,
        product: DbCatalogProduct,
        identifier: LocalizableEntityToken,
        job: CatalogsWriteOnDemandTranslationJob,
    ): DescriptionWriteResult {
        val existingDataForLocale = product.getDataForLocale(job.targetLocaleKey)
        val dataForLocale = existingDataForLocale
            ?: createDataForLocale(session, product, job.targetLocaleKey)
            ?: return DescriptionWriteResult.Skipped(WriteBackOutcome.SKIPPED_NO_LOCALE_ROW)
        val writtenOutcome = if (existingDataForLocale == null) {
            WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW
        } else {
            WriteBackOutcome.WRITTEN
        }

        val existing = dataForLocale.descriptionTranslation
        if (existing != null) {
            return updateExistingTranslation(session, existing, job, writtenOutcome)
        }

        val created = DbCatalogTranslation.createForEntity(
            session = session,
            localizableEntityKlass = DbCatalogProduct::class,
            localizableEntityIdentifier = identifier,
            property = DbCatalogProduct.DbLocalizedData::descriptionTranslation,
            localeKey = job.targetLocaleKey,
            translation = Translation(
                text = job.translation,
                state = Translation.State.TRANSLATED,
                source = job.translationSource,
            ),
        )
        dataForLocale.descriptionTranslation = created
        session.update(dataForLocale)
        return DescriptionWriteResult.Written(created, writtenOutcome)
    }

    private fun createDataForLocale(
        session: WriteSession,
        product: DbCatalogProduct,
        targetLocaleKey: LocaleKey,
    ): DbCatalogProduct.DbLocalizedData? {
        if (product.getTargetLocales()?.contains(targetLocaleKey) == false) return null
        val dataForOriginalLocale = product.getDataForOriginalLocale() ?: return null
        if (!newLocaleTranslationRequester.canRequestMachineTranslations(session, dataForOriginalLocale)) return null

        val createdLocalizedData = newLocaleTranslationRequester.createLocalizedData(
            session = session,
            dbDataForOriginalLocale = dataForOriginalLocale,
            localeKeys = setOf(targetLocaleKey),
        )
        newLocaleTranslationRequester.requestMachineTranslations(
            session = session,
            dbDataForOriginalLocale = dataForOriginalLocale,
            createdLocalizedData = createdLocalizedData,
        )
        return createdLocalizedData
            .map { it.entity }
            .filterIsInstance<DbCatalogProduct.DbLocalizedData>()
            .singleOrNull()
    }

    private fun updateExistingTranslation(
        session: WriteSession,
        existing: DbCatalogTranslation,
        job: CatalogsWriteOnDemandTranslationJob,
        writtenOutcome: WriteBackOutcome,
    ): DescriptionWriteResult {
        val precheck = MachineTranslationTargetUpdatePolicy.precheckTargetUpdate(
            targetSource = existing.source,
            targetState = existing.state,
            targetText = existing.text,
            incomingSource = job.translationSource,
        )
        when (precheck) {
            MachineTranslationTargetUpdatePrecheck.RejectUserOwnedTarget -> {
                logger.warn("On-demand write-back: refusing to overwrite user-owned target")
                return DescriptionWriteResult.Skipped(WriteBackOutcome.SKIPPED_USER_OWNED_TARGET)
            }
            MachineTranslationTargetUpdatePrecheck.RejectIneligibleTargetSource -> {
                return DescriptionWriteResult.Skipped(WriteBackOutcome.SKIPPED_INELIGIBLE_TARGET_SOURCE)
            }
            MachineTranslationTargetUpdatePrecheck.RejectAmazonOverGpt -> {
                logger.warn("On-demand write-back: refusing to overwrite GPT translation with Amazon translation")
                return DescriptionWriteResult.Skipped(WriteBackOutcome.SKIPPED_AMAZON_OVER_GPT)
            }
            MachineTranslationTargetUpdatePrecheck.ProceedToSourceRowCheck -> Unit
        }
        existing.setText(session, job.translation)
        existing.source = job.translationSource
        existing.state = Translation.State.TRANSLATED
        session.update(existing)
        return DescriptionWriteResult.Written(existing, writtenOutcome)
    }

    private fun writeToDynamoWithRetry(request: WriteTranslationForLocaleRequestData) {
        try {
            resilience.retry(
                maxAttempts = DYNAMO_WRITE_MAX_ATTEMPTS,
                initialIntervalMs = DYNAMO_WRITE_INITIAL_INTERVAL_MS,
                maxIntervalMs = DYNAMO_WRITE_MAX_INTERVAL_MS,
            ).execute("on-demand-dynamo-write") {
                translationClient.writeTranslationForLocale(listOf(request)).forEach { status ->
                    when (status.requestStatus) {
                        WriteTranslationStatus.SUCCESS -> Unit
                        WriteTranslationStatus.FAILED -> throw DynamoWriteFailedException()
                        WriteTranslationStatus.REJECTED_EXISTING_OVERRIDE,
                        WriteTranslationStatus.REJECTED_EXISTING_USER_SOURCE,
                        WriteTranslationStatus.REJECTED_EXISTING_TRANSLATOR,
                        WriteTranslationStatus.REJECTED_STALE_VERSION,
                        -> logger.warn(
                            "On-demand Dynamo write rejected: ${status.requestStatus} for " +
                                "${status.localizableStringId} (${status.locale})",
                        )
                    }
                }
            }
        } catch (e: Exception) {
            logger.error(
                e,
                "On-demand Dynamo write failed after retries for ${request.localizableStringId} (${request.locale})",
            )
        }
    }

    private class DynamoWriteFailedException : Exception("On-demand Dynamo write returned FAILED status")
}
