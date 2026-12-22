@file:TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)

package com.faire.catalogs.products.customization.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.products.ProductCustomizationDefaults
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NewTextCustomizationFieldNamer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
) {
    fun nameNewTextFields(product: BrandProductUpdate): BrandProductUpdate {
        val brandToken = product.brandToken?.toToken<BRAND>() ?: return product
        val defaultFieldName by lazy {
            stringTranslator.get(
                brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken),
                ProductCustomizationDefaults.DEFAULT_FIELD_NAME_STRING_KEY,
            )
        }
        return product.copy(
            customizations = product.customizations.map { customization ->
                val instructions = customization.instructions.orEmpty()
                when {
                    !isUnnamedNewTextField(customization.token, customization.type, customization.fieldName) ->
                        customization
                    ProductCustomizationsV2Converter.usesInstructionsAsFieldName(instructions) ->
                        customization.copy(fieldName = instructions, instructions = "")
                    else -> customization.copy(fieldName = defaultFieldName)
                }
            },
            customizationsV2 = product.customizationsV2?.let { customizationsV2 ->
                customizationsV2.copy(
                    customizations = customizationsV2.customizations.map { field ->
                        if (isUnnamedNewTextField(field.token, field.type, field.fieldName)) {
                            field.copy(fieldName = defaultFieldName)
                        } else {
                            field
                        }
                    },
                )
            },
        )
    }

    private fun isUnnamedNewTextField(token: String?, type: CustomizationType?, fieldName: String?): Boolean =
        token == null && ProductCustomizationsV2Converter.isUnnamedTextField(type, fieldName)
}
