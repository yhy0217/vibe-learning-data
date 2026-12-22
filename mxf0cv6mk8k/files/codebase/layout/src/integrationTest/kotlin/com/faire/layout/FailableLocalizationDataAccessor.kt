package com.faire.layout

import com.faire.common.test.ResettableFake
import com.faire.core.localization.persistence.DynamoDbLocalizationDataAccessor
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.localization.persistence.Translation
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringId
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Delegates to the real accessor, with a switch that makes the multi-locale read throw so tests can cover
 * Dynamo-outage paths. The single-locale [getTranslations] reads through it as well, as the interface default does.
 * Records the multi-locale and translation map reads so tests can count Dynamo round trips.
 */
@Singleton
internal class FailableLocalizationDataAccessor @Inject constructor(
    private val delegate: DynamoDbLocalizationDataAccessor,
) : LocalizationDataAccessor by delegate, ResettableFake {
    var failGetTranslationsForLocales: Boolean = false

    private val translationsForLocalesRequests = CopyOnWriteArrayList<TranslationsForLocalesRequest>()
    private val translationMapsRequests = CopyOnWriteArrayList<Set<String>>()
    private val translationMapRequests = CopyOnWriteArrayList<String>()

    val getTranslationsForLocalesRequests: List<TranslationsForLocalesRequest>
        get() = translationsForLocalesRequests.toList()

    /**
     * The root entity ids of each batched translation map read.
     */
    val getTranslationMapsRequests: List<Set<String>>
        get() = translationMapsRequests.toList()

    /**
     * The root entity id of each single translation map read.
     */
    val getTranslationMapRequests: List<String>
        get() = translationMapRequests.toList()

    override fun reset() {
        failGetTranslationsForLocales = false
        translationsForLocalesRequests.clear()
        translationMapsRequests.clear()
        translationMapRequests.clear()
    }

    override fun getTranslationMap(rootEntityId: String, locale: LocaleKey): Map<LocalizableStringId, Translation> {
        translationMapRequests.add(rootEntityId)
        return delegate.getTranslationMap(rootEntityId, locale)
    }

    override fun getTranslationMaps(
        rootEntityIds: Set<String>,
        locale: LocaleKey,
    ): Map<String, Map<LocalizableStringId, Translation>> {
        translationMapsRequests.add(rootEntityIds)
        return delegate.getTranslationMaps(rootEntityIds, locale)
    }

    override fun getTranslations(
        stringIds: Set<LocalizableStringId>,
        locale: LocaleKey,
    ): Map<LocalizableStringId, Translation> {
        return super.getTranslations(stringIds, locale)
    }

    override fun getTranslationsForLocales(
        stringIds: Set<LocalizableStringId>,
        locales: Set<LocaleKey>,
    ): Map<LocalizableStringId, Map<LocaleKey, Translation>> {
        translationsForLocalesRequests.add(TranslationsForLocalesRequest(stringIds, locales))
        check(!failGetTranslationsForLocales) { "Simulated Dynamo failure" }
        return delegate.getTranslationsForLocales(stringIds, locales)
    }

    data class TranslationsForLocalesRequest(
        val stringIds: Set<LocalizableStringId>,
        val locales: Set<LocaleKey>,
    )
}
