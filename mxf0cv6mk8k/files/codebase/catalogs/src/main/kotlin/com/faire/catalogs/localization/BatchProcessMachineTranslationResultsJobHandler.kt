package com.faire.catalogs.localization

import com.faire.catalogs.localization.jobs.BatchProcessMachineTranslationResultsJob
import com.faire.catalogs.localization.jobs.MachineTranslatedFieldJob
import com.faire.catalogs.localization.service.MachineTranslationTargetUpdatePolicy
import com.faire.catalogs.localization.service.MachineTranslationTargetUpdatePrecheck
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.CATALOGS_MACHINE_TRANSLATION_RESULTS_TRANSACTION_CHUNK_SIZE
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableEntityId
import com.faire.localization.LocalizableEntityIdentifier
import com.faire.localization.LocalizableEntityToken
import com.faire.localization.Translation
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.getTableName
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import com.faire.translator.client.MachineTranslationResult
import com.faire.translator.client.WriteTranslationForLocaleRequestData
import com.faire.translator.client.jobs.BumpEntityVersionJob
import com.faire.translator.client.jobs.SqsMessageBodySanitizer
import com.faire.translator.client.util.FieldIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

private val PRODUCT_TABLE_NAME = DbCatalogProduct::class.getTableName()!!

// To accommodate deletions of product variations, we need to allow missing translations for those tables
private val ACCEPTABLE_MISSING_TRANSLATIONS_TABLES = setOf(
    DbCatalogProductVariationMapEntry::class.getTableName()!!,
    DbCatalogProductVariationMapEntryValue::class.getTableName()!!,
)

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class BatchProcessMachineTranslationResultsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val dynamoWriter: MachineTranslationDynamoWriter,
) : JobHandler<BatchProcessMachineTranslationResultsJob> {

    override fun handle(job: BatchProcessMachineTranslationResultsJob): JobRun {
        batchProcessMachineTranslationResults(job.machineTranslationResults)
        return JobRun.done()
    }

    private fun batchProcessMachineTranslationResults(
        machineTranslationResults: List<MachineTranslationResult>,
    ) {
        val chunkSize = settings.get(CATALOGS_MACHINE_TRANSLATION_RESULTS_TRANSACTION_CHUNK_SIZE)
        val enableDynamoWrites = settings.get(LocalizationSetting.ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617)

        val productEntityIdentifiers = machineTranslationResults.asSequence().chunked(chunkSize) { chunk ->
            val dynamoWriteRequests = mutableListOf<WriteTranslationForLocaleRequestData>()

            val productIdentifiers = transactor.callPrimary { session ->
                val processedPairs = chunk.mapNotNull { result ->
                    val translation = processResult(session, result) ?: return@mapNotNull null
                    result to translation
                }
                bumpLocalizableEntitiesVersion(session, processedPairs.map { it.second })

                if (enableDynamoWrites) {
                    processedPairs.mapNotNullTo(dynamoWriteRequests) { (result, _) ->
                        dynamoWriter.buildDynamoWriteRequest(session, result)
                    }
                }

                processedPairs.asSequence()
                    .filter { it.second.localizableEntityTableName == PRODUCT_TABLE_NAME }
                    .mapToSet { it.second.localizableEntityIdentifier }
            }

            if (dynamoWriteRequests.isNotEmpty()) {
                writeToDynamo(dynamoWriteRequests)
            }

            productIdentifiers
        }.flatten().toSet()

        // TODO(FD-219812): stop populating products machine translated fields
        val productTokens = getProductTokensFromProductEntityIdentifiers(productEntityIdentifiers)
        jobPublisher.publishInBatch(productTokens.map { MachineTranslatedFieldJob(it) })
    }

    private fun writeToDynamo(requests: List<WriteTranslationForLocaleRequestData>) {
        try {
            dynamoWriter.writeToDynamoWithRetry(requests)
        } catch (e: MachineTranslationDynamoWriter.DynamoWriteFailedException) {
            val metadata = CustomLogDetails.metadata(
                "failedCount" to e.failed.size,
                "requestCount" to requests.size,
            )
            when (e.cause) {
                null -> logger.warn(
                    throwable = e,
                    message = "DynamoDB write failed after retries, queued for retry",
                    metadata = metadata,
                )
                else -> logger.error(
                    throwable = e,
                    message = "DynamoDB write threw after retries, queued for retry",
                    metadata = metadata,
                )
            }
            publishDynamoWriteJobs(e.failed)
        }
    }

    private fun publishDynamoWriteJobs(notWritten: List<WriteTranslationForLocaleRequestData>) {
        try {
            jobPublisher.publishInBatch(notWritten.map { WriteMachineTranslationToDynamoJob.from(it) })
        } catch (e: Exception) {
            logger.error(
                throwable = e,
                message = "Failed to publish DynamoDB write retry jobs",
                metadata = CustomLogDetails.metadata(
                    "failedCount" to notWritten.size,
                    "localizableStringIds" to notWritten.map { it.localizableStringId },
                ),
            )
        }
    }

    private fun processResult(session: WriteSession, result: MachineTranslationResult): DbCatalogTranslation? {
        val parsedFieldIdentifier = parseFieldIdentifier(result.fieldIdentifier) ?: return null
        val targetTranslation = fetchTargetTranslation(session, result, parsedFieldIdentifier) ?: return null

        if (!shouldUpdateTargetTranslation(session, result, targetTranslation)) return null

        updateTargetTranslation(session, result, targetTranslation)
        return targetTranslation
    }

    private fun parseFieldIdentifier(fieldIdentifier: String): FieldIdentifier? {
        val parsedFieldIdentifier = FieldIdentifier.from(fieldIdentifier)
        if (parsedFieldIdentifier == null) {
            logger.error("Could not parse fieldIdentifier $fieldIdentifier")
        }
        return parsedFieldIdentifier
    }

    private fun fetchTargetTranslation(
        session: ReadSession,
        result: MachineTranslationResult,
        fieldIdentifier: FieldIdentifier,
    ): DbCatalogTranslation? {
        val targetTranslation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
            session,
            fieldIdentifier,
            result.targetLocaleKey,
        )
        if (targetTranslation == null
            && fieldIdentifier.localizableEntityTableName !in ACCEPTABLE_MISSING_TRANSLATIONS_TABLES
        ) {
            logger.error("Target translation not found", metadata = result.toLogMetadata())
        }
        return targetTranslation
    }

    private fun shouldUpdateTargetTranslation(
        session: ReadSession,
        result: MachineTranslationResult,
        targetTranslation: DbCatalogTranslation,
    ): Boolean {
        val precheck = MachineTranslationTargetUpdatePolicy.precheckTargetUpdate(
            targetSource = targetTranslation.source,
            targetState = targetTranslation.state,
            targetText = targetTranslation.text,
            incomingSource = result.translationSource,
        )
        when (precheck) {
            MachineTranslationTargetUpdatePrecheck.RejectUserOwnedTarget -> {
                logger.warn("Attempted to overwrite source content", metadata = result.toLogMetadata())
                return false
            }
            MachineTranslationTargetUpdatePrecheck.RejectIneligibleTargetSource -> {
                // fixes a timing issue where translate job is created before an override is set
                return false
            }
            MachineTranslationTargetUpdatePrecheck.RejectAmazonOverGpt -> {
                logger.warn("Attempted to overwrite GPT translation with Amazon", metadata = result.toLogMetadata())
                return false
            }
            MachineTranslationTargetUpdatePrecheck.ProceedToSourceRowCheck -> {
                val sourceTranslation = CatalogTranslationQueries.getSource(session, targetTranslation)
                if (sourceTranslation == null) {
                    logger.warn("Source translation not found", metadata = result.toLogMetadata())
                    return false
                }
                val currentSourceContent = SqsMessageBodySanitizer.sanitize(sourceTranslation.text)
                if (currentSourceContent != SqsMessageBodySanitizer.sanitize(result.sourceContent)) {
                    logger.warn(
                        "Source content changed since translation was requested",
                        metadata = result.toLogMetadata(),
                    )
                    return false
                }
                return true
            }
        }
    }

    private fun updateTargetTranslation(
        session: WriteSession,
        result: MachineTranslationResult,
        targetTranslation: DbCatalogTranslation,
    ) {
        targetTranslation.setText(session, result.translation)
        targetTranslation.source = result.translationSource
        targetTranslation.state = Translation.State.TRANSLATED
        session.update(targetTranslation)
    }

    private fun bumpLocalizableEntitiesVersion(
        session: ReadSession,
        processedTranslations: List<DbCatalogTranslation>,
    ) {
        val jobs = processedTranslations.map { BumpEntityVersionJob.fromDbTranslation(session, it) }
        jobPublisher.publishInBatch(jobs)
    }

    private fun getProductTokensFromProductEntityIdentifiers(
        productEntityIdentifiers: Set<LocalizableEntityIdentifier>,
    ): Set<Token<PRODUCT>> {
        val identifiersByClass = productEntityIdentifiers.groupBy { it::class }

        val tokenIdentifiers = identifiersByClass[LocalizableEntityToken::class]

        @Suppress("UNCHECKED_CAST")
        val tokensFromIdentifiers = tokenIdentifiers
            ?.mapToSet { (it as LocalizableEntityToken).token as Token<PRODUCT> }
            ?: setOf()

        val idIdentifiers = identifiersByClass[LocalizableEntityId::class]
        val tokensFromDb = if (!idIdentifiers.isNullOrEmpty()) {
            val ids = idIdentifiers.mapToSet { (it as LocalizableEntityId).id }
            val tokens = fetchProductTokensFromDb(ids)

            if (tokens.size != ids.size) {
                logger.error(
                    message = "Mismatch in product tokens fetched from DB",
                    metadata = mapOf(
                        "expectedCount" to ids.size,
                        "actualCount" to tokens.size,
                        "ids" to ids,
                    ),
                )
                throw IllegalStateException("Could not find all product tokens for localizable entity ids")
            }

            tokens
        } else {
            setOf()
        }

        return tokensFromIdentifiers + tokensFromDb
    }

    private fun fetchProductTokensFromDb(ids: Set<Id<out DbEntity>>): Set<Token<PRODUCT>> {
        return transactor.callPrimaryReadOnly { session ->
            @Suppress("UNCHECKED_CAST")
            val productIds = ids as Set<Id<DbCatalogProduct>>
            session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                addIn(products.id, productIds)
                project(products.token)
            }.set()
        }
    }

    private fun MachineTranslationResult.toLogMetadata(): Map<String, Any> {
        return mapOf(
            "fieldIdentifier" to fieldIdentifier,
            "sourceLocaleKey" to sourceLocaleKey,
            "targetLocaleKey" to targetLocaleKey,
            "translation" to translation,
        )
    }
}
