package com.faire.catalogs.client.events

import com.faire.common.Token
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.TranslationSource

/**
 * A machine translation produced on demand at read time (e.g. a PDP description translated via Amazon Translate
 * on a cache miss), published so the owning service can persist it for future views. Crosses the service
 * boundary as an event rather than a direct job because the consumer that performs the write lives in the
 * owning service.
 *
 * [field] and [entityToken] identify the localized field to write: the [field] enum carries the owning table
 * and column, and [entityToken] is the entity (its concrete type varies by [field], hence `Token<*>`). They are
 * passed as typed values rather than a pre-formatted identifier string so the consumer (which owns the schema)
 * need not parse a brittle wire format. [sourceHash] is a `TranslationSourceHash` of the raw source the
 * translation was derived from; the consumer re-hashes its current source and drops the write on mismatch,
 * guarding against persisting a translation of a source that has since changed.
 */
@EventStreamName("catalogs-on-demand-translation-results")
data class OnDemandTranslationProducedEvent(
    val field: LocalizableField,
    val entityToken: Token<*>,
    val sourceLocaleKey: LocaleKey,
    val targetLocaleKey: LocaleKey,
    val sourceHash: String,
    val translation: String,
    val translationSource: TranslationSource,
) : Event {
    override fun shardingKey(): String = "${field.name}.${entityToken.id}"
}
