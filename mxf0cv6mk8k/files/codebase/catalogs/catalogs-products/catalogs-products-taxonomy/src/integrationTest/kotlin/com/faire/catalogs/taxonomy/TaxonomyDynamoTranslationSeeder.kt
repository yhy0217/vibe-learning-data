package com.faire.catalogs.taxonomy

import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.time.Clock
import com.faire.localization.DynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject

internal class TaxonomyDynamoTranslationSeeder @Inject constructor(
    private val transactor: Transactor,
    private val extractor: LocalizableStringExtractor,
    private val localizationDataWriter: LocalizationDataWriter,
    private val clock: Clock,
) {
    fun seed(locale: LocaleKey, textPrefix: String, loadEntities: (ReadSession) -> List<DynamoLocalizable>) {
        seedTexts(locale = locale, loadEntities = loadEntities) { sourceText -> "$textPrefix:$sourceText" }
    }

    fun seedTexts(
        locale: LocaleKey,
        loadEntities: (ReadSession) -> List<DynamoLocalizable>,
        translate: (String) -> String,
    ) {
        val sourceTextsByStringId = transactor.callPrimaryReadOnly { session ->
            loadEntities(session).flatMap { extractor.extract(it).entries }
        }
        for ((stringId, sourceText) in sourceTextsByStringId) {
            localizationDataWriter.createOrUpdateTranslation(
                stringId = stringId,
                sourceText = sourceText,
                sourceLocale = LocaleKey.ENGLISH,
                translation = Translation(
                    text = translate(sourceText),
                    source = TranslationSource.FAKE,
                    locale = locale,
                    state = State.TRANSLATED,
                    createdAt = clock.currentInstant(),
                    updatedAt = clock.currentInstant(),
                ),
            )
        }
    }
}
