package com.faire.catalogs.localization.service

import com.faire.localization.TranslationSource

internal object CatalogTranslationOverrideSourceValidator {
    fun canOverrideSource(source: TranslationSource): Boolean = source != TranslationSource.USER

    fun requireCanOverrideSource(source: TranslationSource, translationId: Long) {
        require(canOverrideSource(source)) {
            "Cannot override USER source translation. Only machine-generated translations can be overridden. " +
                "Translation ID: $translationId, source: $source"
        }
    }
}
