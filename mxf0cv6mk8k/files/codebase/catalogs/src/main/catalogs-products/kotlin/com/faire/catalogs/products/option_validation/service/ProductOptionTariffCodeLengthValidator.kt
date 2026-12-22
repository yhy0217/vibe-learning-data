package com.faire.catalogs.products.option_validation.service

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ValidationContext
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.ProductOptionDatabaseConstraints.TARIFF_CODE_MAX_LENGTH
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.OPTION_TARIFF_CODE_TOO_LONG
import com.faire.proto.product.BrandProductOptionUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates tariff code for product options.
 */
@TagProductArea(ProductArea.TARIFF_CODES)
@Singleton
internal class ProductOptionTariffCodeLengthValidator @Inject internal constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductOptionUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder,
    ) {
        val productOption = validationContext.productOptionUpdate
        val productOptionUpdateMask = validationContext.productOptionUpdateMask

        val tariffCode = productOption.tariffCode ?: return
        if (
            productOptionUpdateMask.contains(BrandProductOptionUpdate::tariffCode)
            && tariffCode.length > TARIFF_CODE_MAX_LENGTH
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "options.tariffCode",
                    type = OPTION_TARIFF_CODE_TOO_LONG,
                    localizedMessage =
                    OPTION_TARIFF_CODE_TOO_LONG.localizedMessageWithFormatArgs(tariffCode, TARIFF_CODE_MAX_LENGTH),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        OPTION_TARIFF_CODE_TOO_LONG.localizationKey,
                        tariffCode,
                        TARIFF_CODE_MAX_LENGTH,
                    ),
                ),
            )
        }
    }
}
