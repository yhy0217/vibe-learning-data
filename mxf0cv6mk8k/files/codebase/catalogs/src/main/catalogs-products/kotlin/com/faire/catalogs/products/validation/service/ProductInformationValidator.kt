package com.faire.catalogs.products.validation.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation.Companion.MAX_CONTENT_LENGTH
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductInformation.FieldName.BEAUTY_AND_WELLNESS_INGREDIENTS
import com.faire.proto.data.ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCT_PAGE)
@Singleton
internal class ProductInformationValidator @Inject constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        val updateMask = validationContext.updateMask
        val productUpdate = validationContext.productUpdate

        if (!updateMask.contains(BrandProductUpdate::productInformation)) return

        if (productUpdate.productInformation.any { (it.fieldContent?.length ?: 0) > MAX_CONTENT_LENGTH }) {
            throw badRequest("Product information cannot be longer than $MAX_CONTENT_LENGTH characters")
        }

        if (productUpdate.productInformation.any {
                it.fieldName == BEAUTY_AND_WELLNESS_INGREDIENTS || it.fieldName == FOOD_AND_BEVERAGE_INGREDIENTS
            } &&
            updateMask.contains(BrandProductUpdate::taxonomyType)
        ) {
            requireRequestNotNull(productUpdate.taxonomyType) {
                "taxonomyType is required for ingredient product information"
            }
        }
    }
}
