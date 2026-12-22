package com.faire.catalogs.products.validation.service

import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.common.HtmlDetector
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.NAME_CONTAINS_HTML
import com.faire.product.exceptions.ProductValidationException.Type.NAME_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.NAME_TOO_LONG
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductNameValidator @Inject internal constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        if (!validationContext.updateMask.contains(BrandProductUpdate::name)) return

        val productUpdate = validationContext.productUpdate
        if (productUpdate.name.isNullOrBlank()) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "name",
                    type = NAME_IS_MISSING,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, NAME_IS_MISSING.localizationKey),
                ),
            )
        } else if (productUpdate.name!!.length > NAME_MAX_LENGTH) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "name",
                    type = NAME_TOO_LONG,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, NAME_TOO_LONG.localizationKey),
                ),
            )
        } else if (productUpdate.brandToken != null && HtmlDetector.containsHtml(productUpdate.name)) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "name",
                    type = NAME_CONTAINS_HTML,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, NAME_CONTAINS_HTML.localizationKey),
                ),
            )
        }
    }
}
