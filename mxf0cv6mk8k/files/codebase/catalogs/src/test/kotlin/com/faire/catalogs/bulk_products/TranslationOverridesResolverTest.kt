package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.TranslationOverridesResolver
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.proto.data.Product.TranslatableField.DESCRIPTION
import com.faire.proto.data.Product.TranslatableField.NAME
import com.faire.proto.data.TranslationOverride
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FRENCH_NAME = "nom"
private const val FRENCH_DESCRIPTION = "description"
private const val GERMAN_DESCRIPTION = "Beschreibung"
private const val SPANISH_NAME = "nombre"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class TranslationOverridesResolverTest {
    private val catalogLocales = setOf(LocaleKey.FRENCH, LocaleKey.GERMAN)

    @Test
    fun `drops a blank description when the product has no custom description in that locale`() {
        val resolved = TranslationOverridesResolver.resolve(
            uploadedOverrides = listOf(blankOverride(DESCRIPTION.name, LocaleKey.FRENCH)),
            catalogLocales = catalogLocales,
            existingOverrides = listOf(
                translationOverride(NAME.name, LocaleKey.FRENCH, FRENCH_NAME),
                translationOverride(DESCRIPTION.name, LocaleKey.GERMAN, GERMAN_DESCRIPTION),
            ),
        )

        assertThat(resolved).isEmpty()
    }

    @Test
    fun `keeps a blank description so it clears the product's custom description in that locale`() {
        val resolved = TranslationOverridesResolver.resolve(
            uploadedOverrides = listOf(blankOverride(DESCRIPTION.name, LocaleKey.FRENCH)),
            catalogLocales = catalogLocales,
            existingOverrides = listOf(translationOverride(DESCRIPTION.name, LocaleKey.FRENCH, FRENCH_DESCRIPTION)),
        )

        assertThat(resolved).containsExactly(translationOverride(DESCRIPTION.name, LocaleKey.FRENCH, ""))
    }

    @Test
    fun `keeps a blank name even when the product has no custom name in that locale`() {
        val resolved = TranslationOverridesResolver.resolve(
            uploadedOverrides = listOf(blankOverride(NAME.name, LocaleKey.FRENCH)),
            catalogLocales = catalogLocales,
            existingOverrides = listOf(),
        )

        assertThat(resolved).containsExactly(translationOverride(NAME.name, LocaleKey.FRENCH, ""))
    }

    @Test
    fun `drops overrides for locales that are not catalog locales`() {
        val resolved = TranslationOverridesResolver.resolve(
            uploadedOverrides = listOf(
                InternalTranslationOverride(fieldName = NAME.name, value = SPANISH_NAME, localeKey = LocaleKey.SPANISH),
            ),
            catalogLocales = catalogLocales,
            existingOverrides = listOf(),
        )

        assertThat(resolved).isEmpty()
    }

    private fun blankOverride(fieldName: String, localeKey: LocaleKey): InternalTranslationOverride {
        return InternalTranslationOverride(fieldName = fieldName, value = "", localeKey = localeKey)
    }

    private fun translationOverride(fieldName: String, localeKey: LocaleKey, fieldValue: String): TranslationOverride {
        return TranslationOverride(fieldName = fieldName, locale = localeKey.toProto(), fieldValue = fieldValue)
    }
}
