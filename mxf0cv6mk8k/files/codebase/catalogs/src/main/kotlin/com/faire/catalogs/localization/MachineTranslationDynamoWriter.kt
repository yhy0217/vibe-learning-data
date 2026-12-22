package com.faire.catalogs.localization

import com.faire.catalogs.localization.service.metrics.MachineTranslationDynamoWriteRequestDroppedMetric
import com.faire.catalogs.localization.service.metrics.MachineTranslationDynamoWriteRequestDroppedMetric.DropReason
import com.faire.catalogs.localization.service.metrics.MachineTranslationDynamoWriteRequestDroppedMetric.Labels
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.LocalizableField
import com.faire.persistence.ReadSession
import com.faire.resilience.Resilience
import com.faire.translator.client.MachineTranslationResult
import com.faire.translator.client.TranslationClient
import com.faire.translator.client.WriteTranslationForLocaleRequestData
import com.faire.translator.client.WriteTranslationStatus
import com.faire.translator.client.human_translations.LocalizableEntityClassByTableNameProvider
import com.faire.translator.client.util.FieldIdentifier
import com.faire.translator.client.util.LocalizableEntityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.Hibernate

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

private const val DYNAMO_WRITE_MAX_ATTEMPTS = 3
private const val DYNAMO_WRITE_INITIAL_INTERVAL_MS = 100L
private const val DYNAMO_WRITE_MAX_INTERVAL_MS = 2000L

@Singleton
internal class MachineTranslationDynamoWriter @Inject constructor(
    private val translationClient: TranslationClient,
    private val localizableEntityClassByTableNameProvider: LocalizableEntityClassByTableNameProvider,
    private val extractor: LocalizableStringExtractor,
    private val localizableEntityResolver: LocalizableEntityResolver,
    private val resilience: Resilience,
) {

    fun buildDynamoWriteRequest(
        session: ReadSession,
        result: MachineTranslationResult,
    ): WriteTranslationForLocaleRequestData? {
        val fieldIdentifier = FieldIdentifier.from(result.fieldIdentifier)
            ?: return dropRequest(result, DropReason.UNPARSEABLE_FIELD_IDENTIFIER)
        val tableName = fieldIdentifier.localizableEntityTableName
        val columnName = fieldIdentifier.localizableEntityColumnName
        val entityIdentifier = fieldIdentifier.localizableEntityIdentifier

        val localizableField = runCatching {
            LocalizableField.valueOf("${tableName.uppercase()}__${columnName.uppercase()}")
        }.getOrNull() ?: return dropRequest(result, DropReason.UNKNOWN_LOCALIZABLE_FIELD)

        val entityClass = localizableEntityClassByTableNameProvider.getEntityClassByTableName(tableName)
            ?: return dropRequest(result, DropReason.UNKNOWN_ENTITY_TABLE)
        val entity = localizableEntityResolver.resolve(session, entityClass, entityIdentifier)
            ?.let { Hibernate.unproxy(it) }
            ?: return dropRequest(result, DropReason.ENTITY_NOT_FOUND)
        val dynamoEntity = entity as? DynamoLocalizableWriter
            ?: return dropRequest(
                result,
                DropReason.NOT_DYNAMO_LOCALIZABLE_WRITER,
                mapOf("entityClass" to entity::class.java.name),
            )

        val localizableStringIds = extractor.extract(dynamoEntity)
        val localizableStringId = localizableStringIds.keys.find { it.field == localizableField }
            ?: return dropRequest(
                result,
                DropReason.MISSING_LOCALIZABLE_STRING_ID,
                mapOf(
                    "entityClass" to dynamoEntity::class.java.name,
                    "extractedFields" to localizableStringIds.keys.map { it.field },
                ),
            )

        return WriteTranslationForLocaleRequestData(
            localizableStringId = localizableStringId,
            locale = result.targetLocaleKey,
            text = result.translation,
            source = result.translationSource,
            version = dynamoEntity.version,
        )
    }

    fun writeToDynamoWithRetry(requests: List<WriteTranslationForLocaleRequestData>) {
        var remaining = requests
        try {
            resilience.retry(
                maxAttempts = DYNAMO_WRITE_MAX_ATTEMPTS,
                initialIntervalMs = DYNAMO_WRITE_INITIAL_INTERVAL_MS,
                maxIntervalMs = DYNAMO_WRITE_MAX_INTERVAL_MS,
            ).execute("batch-mt-dynamo-write") {
                val failed = writeOnce(remaining)
                if (failed.isNotEmpty()) {
                    remaining = failed
                    throw DynamoWriteFailedException(failed)
                }
            }
        } catch (e: Exception) {
            throw e as? DynamoWriteFailedException ?: DynamoWriteFailedException(remaining, e)
        }
    }

    private fun writeOnce(
        requests: List<WriteTranslationForLocaleRequestData>,
    ): List<WriteTranslationForLocaleRequestData> {
        val statuses = translationClient.writeTranslationForLocale(requests)
        val requestsByKey = requests.associateBy { it.localizableStringId to it.locale }
        val failed = mutableListOf<WriteTranslationForLocaleRequestData>()

        for (status in statuses) {
            when (status.requestStatus) {
                WriteTranslationStatus.SUCCESS -> Unit
                WriteTranslationStatus.FAILED -> {
                    val failedRequest = requestsByKey[status.localizableStringId to status.locale]
                    if (failedRequest != null) failed.add(failedRequest)
                }
                WriteTranslationStatus.REJECTED_EXISTING_OVERRIDE,
                WriteTranslationStatus.REJECTED_EXISTING_USER_SOURCE,
                WriteTranslationStatus.REJECTED_EXISTING_TRANSLATOR,
                WriteTranslationStatus.REJECTED_STALE_VERSION,
                -> logger.warn(
                    message = "DynamoDB write rejected",
                    metadata = CustomLogDetails.metadata(
                        "localizableStringId" to status.localizableStringId,
                        "locale" to status.locale,
                        "status" to status.requestStatus,
                    ),
                )
            }
        }

        return failed
    }

    private fun dropRequest(
        result: MachineTranslationResult,
        reason: DropReason,
        details: Map<String, Any> = mapOf(),
    ): WriteTranslationForLocaleRequestData? {
        MachineTranslationDynamoWriteRequestDroppedMetric.increment(Labels.REASON withValue reason)
        logger.warn(
            message = "DynamoDB write request not built for machine translation result",
            metadata = CustomLogDetails.metadata(
                mapOf(
                    "reason" to reason,
                    "fieldIdentifier" to result.fieldIdentifier,
                    "targetLocale" to result.targetLocaleKey,
                ) + details,
            ),
        )
        return null
    }

    internal class DynamoWriteFailedException(
        val failed: List<WriteTranslationForLocaleRequestData>,
        cause: Throwable? = null,
    ) : Exception("${failed.size} DynamoDB write(s) not written", cause)
}
