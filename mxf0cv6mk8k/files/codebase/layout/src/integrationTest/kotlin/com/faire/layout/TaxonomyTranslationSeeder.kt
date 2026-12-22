package com.faire.layout

import com.faire.common.Token
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.TranslationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Seeds Dynamo translations of layout taxonomy fields for integration tests.
 */
@Singleton
internal class TaxonomyTranslationSeeder @Inject constructor(
    private val localizationDataWriter: LocalizationDataWriter,
) {
    /**
     * Stores [text] as the [locale] translation of [rootToken]'s [field], whose English source is [sourceText].
     */
    fun seed(
        rootToken: Token<*>,
        field: LocalizableField,
        stringIdentifier: LocalizableStringIdentifier,
        sourceText: String,
        text: String,
        locale: LocaleKey,
    ) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(
                rootEntityId = rootToken.id,
                field = field,
                stringId = stringIdentifier.value,
            ),
            sourceText = sourceText,
            sourceLocale = LocaleKey.ENGLISH,
            translation = Translation(text = text, source = TranslationSource.FAKE, locale = locale),
        )
    }

    companion object {
        /**
         * `@MethodSource` reference to [entityReadLocales].
         */
        const val ENTITY_READ_LOCALES = "com.faire.layout.TaxonomyTranslationSeeder#entityReadLocales"

        /**
         * The locales that read taxonomy from the entity columns and never from Dynamo, for `@MethodSource`.
         */
        @JvmStatic
        fun entityReadLocales(): List<LocaleKey> {
            return listOf(LocaleKey.ENGLISH, LocaleKey.GIBBERISH, LocaleKey.STRING_ID)
        }
    }
}
