package com.faire.catalogs.taxes.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.taxes.TariffCodeValidator
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TARIFF_CODES)

/**
 * This class is responsible for clearing invalid tariff codes from product options in the database.
 * It checks if the provided tariff code matches the product option's tariff code or predicted tariff code,
 * and if so, it clears it from the database.
 */
@TagProductArea(ProductArea.TARIFF_CODES)
@Singleton
internal class ClearInvalidTariffCodeHelper @Inject internal constructor(
    private val tariffCodeValidator: TariffCodeValidator,
) {
    fun clearInvalidTariffCodeFromDbProductOption(
        session: WriteSession,
        dbProductOption: DbCatalogProductOption,
        tariffCode: String,
    ) {
        val productOptionToken = dbProductOption.token
        val productOptionTariffCode = dbProductOption.tariffCode
        val normalizedProductOptionTariffCode = tariffCodeValidator.normalizeNullableHs6Code(productOptionTariffCode)

        val productOptionPredictedTariffCode = dbProductOption.predictedTariffCode
        val normalizedProductOptionPredictedTariffCode = tariffCodeValidator.normalizeNullableHs6Code(
            hs6Code = productOptionPredictedTariffCode,
        )

        val foundInvalidTariffCode =
            tariffCode == productOptionTariffCode ||
                tariffCode == normalizedProductOptionTariffCode
        if (foundInvalidTariffCode) {
            logger.warn("Clearing invalid tariff code $tariffCode from $productOptionToken")
            dbProductOption.tariffCode = null
        }

        val foundInvalidPredictedTariffCode =
            tariffCode == productOptionPredictedTariffCode ||
                tariffCode == normalizedProductOptionPredictedTariffCode
        if (foundInvalidPredictedTariffCode) {
            logger.warn("Clearing invalid predicted tariff code $tariffCode from $productOptionToken")
            dbProductOption.predictedTariffCode = null
        }

        if (!foundInvalidTariffCode && !foundInvalidPredictedTariffCode) {
            logger.info(
                "Invalid tariff code $tariffCode is no longer on $productOptionToken, " +
                    "it's now ${dbProductOption.bestTariffCode}",
            )
        }

        session.update(dbProductOption)
    }
}
