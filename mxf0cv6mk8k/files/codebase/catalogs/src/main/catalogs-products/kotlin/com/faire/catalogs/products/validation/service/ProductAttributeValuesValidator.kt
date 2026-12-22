package com.faire.catalogs.products.validation.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.common.TokenType
import com.faire.common.isValidTokenOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.BLANK_STRING_ATTRIBUTE_VALUE
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttributeType.TEXT
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.LocalizedMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.TAXONOMY)
@Singleton
internal class ProductAttributeValuesValidator @Inject constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        if (!validationContext.updateMask.contains(BrandProductUpdate::attributeValues)) return

        validateProductAttributeValues(
            productToken = validationContext.productUpdate.token,
            attributeValues = validationContext.productUpdate.attributeValues,
            errorsBuilder = errorsBuilder,
        )
    }

    private fun validateProductAttributeValues(
        productToken: String?,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        if (attributeValues.any { !it.attribute?.token.isValidTokenOf(TokenType.TAXONOMY_ATTRIBUTE) }) {
            throw badRequest("Attributes must have attribute tokens.")
        }

        if (attributeValues.any { it.values.isEmpty() }) {
            throw badRequest("There must be at least one attribute value.")
        }
        // An attribute value is valid if it has a valid token or if it has a non-null intValue or strValue,
        // but not if it has both.
        // Here we want to check if there are any invalid attribute values and throw if we find one.
        val attributeValuesHaveMissingTokenAndValue = attributeValues.any { attributeAndValues ->
            attributeAndValues.values.any { attributeValue ->
                !(
                    attributeValue.token.isValidTokenOf(TokenType.TAXONOMY_ATTRIBUTE_VALUE) xor
                        (attributeValue.intValue != null || attributeValue.strValue != null)
                    )
            }
        }
        if (attributeValuesHaveMissingTokenAndValue) {
            throw badRequest("Attribute values must have attribute value tokens or either integer or string values.")
        }

        validateTextAttributes(productToken, attributeValues, errorsBuilder)
    }

    private fun validateTextAttributes(
        productToken: String?,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        for (attributeValue in attributeValues.filter { it.attribute?.type == TEXT }) {
            val singleValue = attributeValue.values.singleOrNull()
                ?: throw badRequest(
                    "String attributes must have a single value. " +
                        "AttributeValue: $attributeValue for  Product: $productToken",
                )

            requireRequest(singleValue.token == null) {
                "String attributes can't link to a taxonomy attribute value."
            }

            if (singleValue.strValue.isNullOrBlank()) {
                errorsBuilder.add(
                    ProductValidationException(
                        type = BLANK_STRING_ATTRIBUTE_VALUE,
                        localizedMessage = LocalizedMessage(
                            BLANK_STRING_ATTRIBUTE_VALUE.localizationKey,
                        ),
                        debugMessage = stringTranslator.get(
                            LocaleKey.ENGLISH,
                            BLANK_STRING_ATTRIBUTE_VALUE.localizationKey,
                        ),
                    ),
                )
            }
        }
    }
}
