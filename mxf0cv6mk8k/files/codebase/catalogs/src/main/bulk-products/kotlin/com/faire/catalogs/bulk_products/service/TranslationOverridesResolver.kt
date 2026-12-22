package com.faire.catalogs.bulk_products.service

import com.faire.core.localization.InternalTranslationOverride
import com.faire.localization.LocaleKey
import com.faire.proto.data.Product
import com.faire.proto.data.TranslationOverride

internal object TranslationOverridesResolver {
    fun resolve(
        uploadedOverrides: List<InternalTranslationOverride>,
        catalogLocales: Set<LocaleKey>,
        existingOverrides: List<TranslationOverride>,
    ): List<TranslationOverride> {
        return uploadedOverrides.asSequence()
            .filter { it.localeKey in catalogLocales }
            .filter { shouldSend(it, existingOverrides) }
            .map { TranslationOverride(fieldName = it.fieldName, locale = it.localeKey.toProto(), fieldValue = it.value) }
            .toList()
    }

    private fun shouldSend(
        uploadedOverride: InternalTranslationOverride,
        existingOverrides: List<TranslationOverride>,
    ): Boolean {
        return when {
            !uploadedOverride.value.isNullOrEmpty() -> true
            uploadedOverride.fieldName == Product.TranslatableField.NAME.name -> true
            else -> existingOverrides.any { existing ->
                existing.fieldName == uploadedOverride.fieldName && existing.locale == uploadedOverride.localeKey.toProto()
            }
        }
    }
}
