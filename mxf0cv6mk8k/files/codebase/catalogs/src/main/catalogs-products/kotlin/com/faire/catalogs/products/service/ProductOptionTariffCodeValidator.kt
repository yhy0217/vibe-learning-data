@file:TagProductArea(ProductArea.TARIFF_CODES)

package com.faire.catalogs.products.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.service.LocalizedMessage
import com.faire.taxes.TariffCodeValidator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductOptionTariffCodeValidator @Inject constructor(
    private val tariffCodeValidator: TariffCodeValidator,
    private val stringTranslator: StringTranslator,
) {
    fun validateTariffCodes(options: Collection<BrandProductOptionUpdate>): Map<String, String?> =
        tariffCodeValidator.validateAll(options.mapNotNull { it.tariffCode }.filter { it.isNotEmpty() })

    /**
     * Returns the normalized HS6 code to persist for [option], or null when the option should have no code.
     *
     * An option that this update removes from the catalog keeps [currentTariffCode] when the submitted code is not a
     * valid HS6 code. A code that was accepted when it was stored can later be flagged invalid in
     * `known_tariff_codes`, and a brand deleting the option has no way to correct it, so rejecting the update would
     * leave the option permanently undeletable.
     */
    fun validateTariffCode(
        option: BrandProductOptionUpdate,
        currentTariffCode: String?,
        validatedTariffCodes: Map<String, String?>,
    ): String? {
        val tariffCode = option.tariffCode!!
        if (tariffCode.isEmpty()) return null

        val normalizedTariffCode = validatedTariffCodes.getValue(tariffCode)
        if (normalizedTariffCode != null) return normalizedTariffCode
        if (option.lifecycleState == SOFT_DELETED) return currentTariffCode

        throw ProductValidationException(
            fieldName = "options.tariffCode",
            type = ProductValidationException.Type.OPTION_TARIFF_CODE_INVALID,
            localizedMessage = LocalizedMessage(
                localizationKey = "product_option.validation.tariff_code_invalid",
            ),
            debugMessage = stringTranslator.get(
                LocaleKey.ENGLISH,
                "product_option.validation.tariff_code_invalid",
            ),
        )
    }
}
