package com.faire.catalogs.localization

import com.faire.core.jobqueue.MqJob
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringId
import com.faire.localization.TranslationSource
import com.faire.translator.client.WriteTranslationForLocaleRequestData

/**
 * Retries one machine translation that the batch callback could not write to DynamoDB.
 *
 * [version] is the entity version the first attempt sent, so DynamoDB rejects the retry as stale once the entity has
 * changed instead of overwriting newer content.
 */
internal data class WriteMachineTranslationToDynamoJob(
    val localizableStringId: LocalizableStringId,
    val locale: LocaleKey,
    val text: String,
    val source: TranslationSource,
    val version: Long,
) : MqJob {
    fun toRequest(): WriteTranslationForLocaleRequestData {
        return WriteTranslationForLocaleRequestData(
            localizableStringId = localizableStringId,
            locale = locale,
            text = text,
            source = source,
            version = version,
        )
    }

    companion object {
        fun from(request: WriteTranslationForLocaleRequestData): WriteMachineTranslationToDynamoJob {
            return WriteMachineTranslationToDynamoJob(
                localizableStringId = request.localizableStringId,
                locale = request.locale,
                text = request.text,
                source = request.source,
                version = request.version,
            )
        }
    }
}
