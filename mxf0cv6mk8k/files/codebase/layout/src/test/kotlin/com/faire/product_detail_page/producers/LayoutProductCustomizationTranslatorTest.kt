package com.faire.product_detail_page.producers

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.layout.persistence.DbProductCustomization
import com.faire.layout.persistence.ReplicatedAllowedValue
import com.faire.layout.persistence.ReplicatedAllowedValues
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.product_detail_page.producers.LayoutProductCustomizationTranslator.CustomizationStringIds
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

private const val PRODUCT_TOKEN = "p_product"
private const val TRANSLATED_TOKEN = "pc_translated"
private const val UNTRANSLATED_TOKEN = "pc_untranslated"
private const val SOURCE_INSTRUCTIONS = "Inserisci qui le iniziali"
private const val OTHER_SOURCE_INSTRUCTIONS = "Scegli il colore"
private const val TRANSLATED_INSTRUCTIONS = "Enter the initials here"
private const val SOURCE_FIELD_NAME = "Iniziali"
private const val OTHER_SOURCE_FIELD_NAME = "Colore"
private const val TRANSLATED_FIELD_NAME = "Initials"
private const val TRANSLATED_ALLOWED_VALUE_TOKEN = "pcav_translated"
private const val SOURCE_ALLOWED_VALUE_TOKEN = "pcav_source"
private const val SOURCE_ALLOWED_VALUE = "Rosso"
private const val OTHER_SOURCE_ALLOWED_VALUE = "Blu"
private const val TRANSLATED_ALLOWED_VALUE = "Red"
private const val LIST_CUSTOMIZATION_TOKEN = "pc_list"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutProductCustomizationTranslatorTest {
    private val translatedInstructionsId = stringId(LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS)
    private val untranslatedInstructionsId = stringId(LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS)
    private val translatedFieldNameId = stringId(LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME)
    private val untranslatedFieldNameId = stringId(LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME)
    private val stringIds = CustomizationStringIds(
        instructions = mapOf(
            TRANSLATED_TOKEN to translatedInstructionsId,
            UNTRANSLATED_TOKEN to untranslatedInstructionsId,
        ),
        fieldNames = mapOf(
            TRANSLATED_TOKEN to translatedFieldNameId,
            UNTRANSLATED_TOKEN to untranslatedFieldNameId,
        ),
        allowedValues = mapOf(),
    )
    private val product = LayoutProduct(
        token = PRODUCT_TOKEN,
        customizations = listOf(
            customization(TRANSLATED_TOKEN, SOURCE_INSTRUCTIONS, SOURCE_FIELD_NAME),
            customization(UNTRANSLATED_TOKEN, OTHER_SOURCE_INSTRUCTIONS, OTHER_SOURCE_FIELD_NAME),
        ),
    )

    @Test
    fun `translates instructions of customizations that have a translation`() {
        val translated = translate(mapOf(translatedInstructionsId to TRANSLATED_INSTRUCTIONS))

        assertThat(translated.customizations.map { it.instructions })
            .containsExactly(TRANSLATED_INSTRUCTIONS, OTHER_SOURCE_INSTRUCTIONS)
    }

    @Test
    fun `v2 customizations carry the translated product level instructions`() {
        val translated = translate(mapOf(translatedInstructionsId to TRANSLATED_INSTRUCTIONS))

        assertThat(ProductCustomizationsV2Converter.toV2(translated.customizations)!!.instructions)
            .isEqualTo(TRANSLATED_INSTRUCTIONS)
    }

    @Test
    fun `keeps the source instructions when no translation exists`() {
        val translated = translate(mapOf(stringId(LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS) to "x"))

        assertThat(translated.customizations.map { it.instructions })
            .containsExactly(SOURCE_INSTRUCTIONS, OTHER_SOURCE_INSTRUCTIONS)
        assertThat(ProductCustomizationsV2Converter.toV2(translated.customizations)!!.instructions)
            .isEqualTo(SOURCE_INSTRUCTIONS)
    }

    @Test
    fun `keeps the source text of a customization without string ids`() {
        val translated = LayoutProductCustomizationTranslator.translate(
            product = product,
            stringIds = CustomizationStringIds.NONE,
            translations = mapOf(
                translatedInstructionsId to TRANSLATED_INSTRUCTIONS,
                translatedFieldNameId to TRANSLATED_FIELD_NAME,
            ),
        )

        assertThat(translated.customizations.map { it.instructions })
            .containsExactly(SOURCE_INSTRUCTIONS, OTHER_SOURCE_INSTRUCTIONS)
        assertThat(translated.customizations.map { it.fieldName })
            .containsExactly(SOURCE_FIELD_NAME, OTHER_SOURCE_FIELD_NAME)
    }

    @Test
    fun `translates field names of customizations that have a translation in v1 and v2`() {
        val translated = translate(mapOf(translatedFieldNameId to TRANSLATED_FIELD_NAME))

        assertThat(translated.customizations.map { it.fieldName })
            .containsExactly(TRANSLATED_FIELD_NAME, OTHER_SOURCE_FIELD_NAME)
        assertThat(ProductCustomizationsV2Converter.toV2(translated.customizations)!!.customizations.map { it.fieldName })
            .containsExactly(TRANSLATED_FIELD_NAME, OTHER_SOURCE_FIELD_NAME)
    }

    @Test
    fun `translates instructions and field names from the same translation map`() {
        val translated = translate(
            mapOf(
                translatedInstructionsId to TRANSLATED_INSTRUCTIONS,
                translatedFieldNameId to TRANSLATED_FIELD_NAME,
            ),
        )

        with(translated.customizations.first()) {
            assertThat(instructions).isEqualTo(TRANSLATED_INSTRUCTIONS)
            assertThat(fieldName).isEqualTo(TRANSLATED_FIELD_NAME)
        }
    }

    @Test
    fun `translates a field name whose source text is unset`() {
        val productWithoutFieldName = product.copy(
            customizations = listOf(customization(TRANSLATED_TOKEN, SOURCE_INSTRUCTIONS, fieldName = null)),
        )

        val translated = LayoutProductCustomizationTranslator.translate(
            product = productWithoutFieldName,
            stringIds = stringIds,
            translations = mapOf(translatedFieldNameId to TRANSLATED_FIELD_NAME),
        )

        assertThat(translated.customizations.single().fieldName).isEqualTo(TRANSLATED_FIELD_NAME)
    }

    @Test
    fun `translates allowed values that have a translation and keeps the source otherwise`() {
        val translatedValueId = LocalizableStringId(
            rootEntityId = PRODUCT_TOKEN,
            field = LocalizableField.PRODUCT_CUSTOMIZATION_ALLOWED_VALUES__VALUE,
            stringId = UUID.randomUUID(),
        )
        val allowedValueStringIds = CustomizationStringIds(
            instructions = mapOf(),
            fieldNames = mapOf(),
            allowedValues = mapOf(TRANSLATED_ALLOWED_VALUE_TOKEN to translatedValueId),
        )
        val layoutProduct = LayoutProduct(
            token = PRODUCT_TOKEN,
            customizations = listOf(
                ProductCustomization(
                    token = LIST_CUSTOMIZATION_TOKEN,
                    allowedValues = listOf(
                        ProductCustomizationAllowedValue(
                            token = TRANSLATED_ALLOWED_VALUE_TOKEN,
                            value_ = SOURCE_ALLOWED_VALUE,
                        ),
                        ProductCustomizationAllowedValue(
                            token = SOURCE_ALLOWED_VALUE_TOKEN,
                            value_ = OTHER_SOURCE_ALLOWED_VALUE,
                        ),
                    ),
                ),
            ),
        )

        val translated = LayoutProductCustomizationTranslator.translate(
            product = layoutProduct,
            stringIds = allowedValueStringIds,
            translations = mapOf(translatedValueId to TRANSLATED_ALLOWED_VALUE),
        )

        assertThat(translated.customizations.single().allowedValues.map { it.value_ })
            .containsExactly(TRANSLATED_ALLOWED_VALUE, OTHER_SOURCE_ALLOWED_VALUE)
    }

    @Test
    fun `collectStringIds gathers allowed value localizable string ids by token`() {
        val stringIdentifier = LocalizableStringIdentifier.generate()
        val customization = mockk<DbProductCustomization>()
        every { customization.allowedValues } returns ReplicatedAllowedValues(
            values = listOf(
                ReplicatedAllowedValue(
                    token = TRANSLATED_ALLOWED_VALUE_TOKEN,
                    value = SOURCE_ALLOWED_VALUE,
                    valueLocalizableStringId = stringIdentifier,
                ),
                ReplicatedAllowedValue(
                    token = SOURCE_ALLOWED_VALUE_TOKEN,
                    value = OTHER_SOURCE_ALLOWED_VALUE,
                    valueLocalizableStringId = null,
                ),
            ),
        )
        every { customization.instructionsLocalizableStringId } returns null
        every { customization.fieldNameLocalizableStringId } returns null

        val collectedStringIds = LayoutProductCustomizationTranslator.collectStringIds(
            session = mockk(),
            productToken = PRODUCT_TOKEN.toToken(),
            customizations = listOf(customization),
        )

        val expectedId = LocalizableStringId(
            rootEntityId = PRODUCT_TOKEN,
            field = LocalizableField.PRODUCT_CUSTOMIZATION_ALLOWED_VALUES__VALUE,
            stringId = stringIdentifier.value,
        )
        with(collectedStringIds) {
            assertThat(allowedValues)
                .containsExactlyEntriesOf(mapOf(TRANSLATED_ALLOWED_VALUE_TOKEN to expectedId))
            assertThat(all).contains(expectedId)
        }
    }

    private fun translate(translations: Map<LocalizableStringId, String>): LayoutProduct {
        return LayoutProductCustomizationTranslator.translate(
            product = product,
            stringIds = stringIds,
            translations = translations,
        )
    }

    private fun stringId(field: LocalizableField): LocalizableStringId {
        return LocalizableStringId(PRODUCT_TOKEN, field, UUID.randomUUID())
    }

    private fun customization(token: String, instructions: String, fieldName: String?): ProductCustomization {
        return ProductCustomization(
            token = token,
            type = CustomizationType.TEXT,
            active = true,
            instructions = instructions,
            fieldName = fieldName,
        )
    }
}
