package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.DbProductCustomization
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.ReadSession
import com.faire.proto.data.LayoutProduct

internal object LayoutProductCustomizationTranslator {
    data class CustomizationStringIds(
        val instructions: Map<String, LocalizableStringId>,
        val fieldNames: Map<String, LocalizableStringId>,
        val allowedValues: Map<String, LocalizableStringId>,
    ) {
        val all: List<LocalizableStringId>
            get() = instructions.values + fieldNames.values + allowedValues.values

        companion object {
            val NONE = CustomizationStringIds(instructions = mapOf(), fieldNames = mapOf(), allowedValues = mapOf())
        }
    }

    fun collectStringIds(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        customizations: List<DbProductCustomization>,
    ): CustomizationStringIds {
        fun stringId(field: LocalizableField, stringIdentifier: LocalizableStringIdentifier): LocalizableStringId =
            LocalizableStringId(productToken.id, field, stringIdentifier.value)

        return CustomizationStringIds(
            instructions = customizations.mapNotNull { customization ->
                customization.instructionsLocalizableStringId?.let { stringIdentifier ->
                    customization.token.id to
                        stringId(LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS, stringIdentifier)
                }
            }.toMap(),
            fieldNames = customizations.mapNotNull { customization ->
                customization.fieldNameLocalizableStringId?.let { stringIdentifier ->
                    customization.token.id to
                        stringId(LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME, stringIdentifier)
                }
            }.toMap(),
            allowedValues = customizations.flatMap { customization ->
                customization.allowedValues?.values.orEmpty().mapNotNull { allowedValue ->
                    allowedValue.valueLocalizableStringId?.let { stringIdentifier ->
                        allowedValue.token to stringId(
                            field = LocalizableField.PRODUCT_CUSTOMIZATION_ALLOWED_VALUES__VALUE,
                            stringIdentifier = stringIdentifier,
                        )
                    }
                }
            }.toMap(),
        )
    }

    fun translate(
        product: LayoutProduct,
        stringIds: CustomizationStringIds,
        translations: Map<LocalizableStringId, String>,
    ): LayoutProduct {
        if (translations.isEmpty()) {
            return product
        }

        return product.copy(
            customizations = product.customizations.map { customization ->
                customization.copy(
                    instructions = stringIds.instructions[customization.token]?.let { translations[it] }
                        ?: customization.instructions,
                    fieldName = stringIds.fieldNames[customization.token]?.let { translations[it] }
                        ?: customization.fieldName,
                    allowedValues = customization.allowedValues.map { allowedValue ->
                        allowedValue.copy(
                            value_ = allowedValue.token?.let { stringIds.allowedValues[it] }?.let { translations[it] }
                                ?: allowedValue.value_,
                        )
                    },
                )
            },
        )
    }
}
